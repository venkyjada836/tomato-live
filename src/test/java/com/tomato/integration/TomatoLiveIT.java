package com.tomato.integration;

import com.tomato.dispatch.DispatchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the whole app over HTTP against real PostgreSQL, Redis and RabbitMQ.
 * Start them with "docker compose up -d postgres redis rabbitmq", then "mvnw verify".
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.jwt.secret=integration-test-secret-0123456789-abcdef",
                "app.evaluation.enabled=true",
                "app.payment.webhook-secret=whsec_test",
                "app.ai.api-key="
        }
)
class TomatoLiveIT {

    // The app does this in main(), which @SpringBootTest does not call.
    static {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    DispatchService dispatchService;

    private final JsonMapper json = JsonMapper.builder().build();
    private final HttpClient http = HttpClient.newHttpClient();

    // Every test works in its own part of the map, so riders of other tests are out of reach.
    private final double lat = ThreadLocalRandom.current().nextDouble(-60, 60);
    private final double lng = ThreadLocalRandom.current().nextDouble(-170, 170);

    // ---- contract

    @Test
    void orderGoesFromPlacedToDelivered() throws Exception {
        World world = world(1, 1, 1, 2);
        Actor rider = world.riders.get(0);
        Actor customer = world.customers.get(0);
        Actor restaurant = world.restaurants.get(0);
        String order = placeOrder(customer, restaurant, UUID.randomUUID().toString());

        assertEquals(409, status(restaurant, order, "ACCEPTED").code, "unpaid order");
        assertEquals("processed", pay(order, UUID.randomUUID().toString()).get("result"));
        assertEquals(409, status(restaurant, order, "READY").code, "skipped a step");

        var events = new ConcurrentLinkedQueue<Map<?, ?>>();
        Future<?> stream = Executors.newSingleThreadExecutor().submit(() -> track(customer, order, events));
        await("first event", 3, () -> events.isEmpty() ? null : events.peek());

        assertEquals(200, status(restaurant, order, "ACCEPTED").code);
        assertEquals(200, status(restaurant, order, "READY").code);
        String offer = awaitOffer(rider, order, 5);
        assertEquals(200, accept(rider, offer).code);
        assertEquals(200, status(rider, order, "PICKED_UP").code);

        ping(rider, lat + 0.004, lng + 0.004);
        await("moved rider on the stream", 3, () -> events.stream()
                .filter(e -> e.get("rider") instanceof Map<?, ?> r
                        && Math.abs(((Number) r.get("lat")).doubleValue() - (lat + 0.004)) < 0.0001
                        && e.get("eta_minutes") != null)
                .findFirst().orElse(null));

        assertEquals(200, status(rider, order, "DELIVERED").code);
        stream.get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(events.stream().anyMatch(e -> "DELIVERED".equals(e.get("status"))));
        assertEquals(409, status(rider, order, "DELIVERED").code);
        assertEquals(0, activeOrders(rider));
    }

    @Test
    void errorsShareOneFormat() throws Exception {
        World world = world(1, 2, 2, 2);
        Actor customer = world.customers.get(0);
        String order = placeOrder(customer, world.restaurants.get(0), "k1");

        List<Reply> replies = List.of(
                call("GET", "/api/orders/" + order, null, null),
                call("GET", "/api/orders/" + order, world.customers.get(1).token, null),
                call("GET", "/api/orders/" + order + "/track", world.customers.get(1).token, null),
                call("GET", "/api/orders/not-a-uuid", customer.token, null),
                call("GET", "/api/orders/" + UUID.randomUUID(), customer.token, null),
                call("POST", "/api/orders", customer.token, "{}", "Idempotency-Key", "x"),
                call("POST", "/api/orders", customer.token, "{broken", "Idempotency-Key", "x"),
                call("POST", "/api/orders", customer.token, orderBody(world.restaurants.get(0))),
                status(world.restaurants.get(1), order, "ACCEPTED"),
                call("POST", "/api/payments/webhook", null, "{}", "X-Signature", "t=1,v1=00")
        );
        List<Integer> codes = replies.stream().map(r -> r.code).toList();
        assertEquals(List.of(401, 403, 403, 400, 404, 400, 400, 400, 403, 401), codes);
        for (Reply reply : replies) {
            assertTrue(reply.body.keySet().containsAll(
                    Set.of("status", "error", "message", "path", "timestamp")), reply.toString());
        }
    }

    @Test
    void repeatedCreateMakesOneOrder() throws Exception {
        World world = world(0, 1, 1, 2);
        Actor customer = world.customers.get(0);
        String key = UUID.randomUUID().toString();
        List<Reply> replies = inParallel(20, i -> call("POST", "/api/orders", customer.token,
                orderBody(world.restaurants.get(0)), "Idempotency-Key", key));

        assertEquals(1, replies.stream().map(r -> r.get("id")).distinct().count());
        assertTrue(replies.stream().allMatch(r -> r.code == 201));
        String other = orderBody(world.restaurants.get(0)).replace("250", "300");
        assertEquals(409, call("POST", "/api/orders", customer.token, other,
                "Idempotency-Key", key).code);
    }

    @Test
    void repeatedWebhookPaysOnce() throws Exception {
        World world = world(0, 1, 1, 2);
        String order = placeOrder(world.customers.get(0), world.restaurants.get(0), "k");
        String event = UUID.randomUUID().toString();
        List<Reply> replies = inParallel(20, i -> pay(order, event));

        assertTrue(replies.stream().allMatch(r -> r.code == 200));
        assertEquals(1, replies.stream().filter(r -> "processed".equals(r.get("result"))).count());
        assertEquals("already_paid", pay(order, UUID.randomUUID().toString()).get("result"));
        assertEquals(1, count("SELECT count(*) FROM payments WHERE order_id = ?", order));
    }

    @Test
    void cancelledOrderLeavesDispatch() throws Exception {
        World world = world(1, 1, 1, 2);
        Actor customer = world.customers.get(0);
        String order = readyOrder(world, 0);
        awaitOffer(world.riders.get(0), order, 5);
        assertEquals(409, status(customer, order, "CANCELLED").code, "food is ready");

        String early = placeOrder(customer, world.restaurants.get(0), "early");
        pay(early, UUID.randomUUID().toString());
        assertEquals(200, status(customer, early, "CANCELLED").code);
        assertEquals("REFUND_PENDING", call("GET", "/api/orders/" + early,
                customer.token, null).get("paymentStatus"));
        assertEquals(409, status(world.restaurants.get(0), early, "ACCEPTED").code);
    }

    @Test
    void supportAnswersFromTheOrder() throws Exception {
        World world = world(0, 1, 2, 2);
        placeOrder(world.customers.get(0), world.restaurants.get(0), "unpaid");
        Reply unpaid = call("POST", "/api/support/ask", world.customers.get(0).token,
                "{\"question\":\"Where is my order?\"}");
        assertTrue(unpaid.get("answer").toString().contains("waiting for payment"));

        String order = readyOrder(world, 0);
        String body = "{\"order_id\":\"" + order + "\",\"question\":\"Why is it late?\"}";
        Reply onTime = call("POST", "/api/support/ask", world.customers.get(0).token, body);
        assertEquals("READY", onTime.get("status"));
        assertEquals("NONE", onTime.get("delay_reason"));

        jdbc.update("UPDATE order_events SET created_at = now() - interval '9 minutes' "
                + "WHERE order_id = ? AND status = 'READY'", UUID.fromString(order));
        Reply late = call("POST", "/api/support/ask", world.customers.get(0).token, body);
        assertEquals("NO_RIDER_AVAILABLE", late.get("delay_reason"));
        assertTrue(late.get("answer").toString().contains("running late"));
        assertTrue(((List<?>) late.get("tools_used")).contains("get_order_status"));
        assertEquals(403, call("POST", "/api/support/ask",
                world.customers.get(1).token, body).code);
    }

    // ---- dispatch

    @Test
    void nearestOnlineRiderIsAskedFirst() throws Exception {
        World world = world(4, 1, 1, 2);
        ping(world.riders.get(0), lat + 0.020, lng);
        ping(world.riders.get(1), lat + 0.005, lng);
        ping(world.riders.get(2), lat + 0.001, lng);
        ping(world.riders.get(3), lat + 0.300, lng);
        // The closest rider has been silent for over a minute.
        seen(List.of(world.riders.get(2)), System.currentTimeMillis() - 61_000);

        String order = readyOrder(world, 0);
        assertEquals(200, decline(world.riders.get(1), awaitOffer(world.riders.get(1), order, 5)).code);
        assertEquals(200, decline(world.riders.get(0), awaitOffer(world.riders.get(0), order, 5)).code);
        Thread.sleep(3000);
        assertEquals(List.of(), offers(world.riders.get(3)), "30 km away");
    }

    @Test
    void unansweredOfferMovesToTheNextRider() throws Exception {
        World world = world(2, 1, 1, 2);
        ping(world.riders.get(0), lat + 0.001, lng);
        ping(world.riders.get(1), lat + 0.010, lng);
        String order = readyOrder(world, 0);
        String first = awaitOffer(world.riders.get(0), order, 5);

        for (int i = 0; i < 5; i++) {
            Thread.sleep(5000);
            ping(world.riders.get(1), lat + 0.010, lng);
            assertEquals(List.of(), offers(world.riders.get(1)), "offered too early");
        }
        awaitOffer(world.riders.get(1), order, 10);
        assertEquals(410, accept(world.riders.get(0), first).code);
    }

    @Test
    void parallelDispatchCreatesOneOffer() throws Exception {
        World world = world(10, 1, 5, 2);
        for (int n = 0; n < 5; n++) {
            // No rider is online while the order becomes READY, so no offer exists yet.
            seen(world.riders, System.currentTimeMillis() - 61_000);
            String order = readyOrder(world, n);
            Thread.sleep(200);
            // A real ping: the app may have already removed the silent riders' positions.
            for (Actor rider : world.riders) {
                ping(rider, lat, lng);
            }
            inParallel(30, i -> {
                dispatchService.dispatchOrder(UUID.fromString(order));
                return null;
            });
            assertEquals(1, count("SELECT count(*) FROM rider_offers WHERE order_id = ?", order));
        }
    }

    @Test
    void parallelAcceptsOfOneOfferSucceedOnce() throws Exception {
        World world = world(1, 1, 1, 2);
        Actor rider = world.riders.get(0);
        String offer = awaitOffer(rider, readyOrder(world, 0), 5);
        List<Reply> replies = inParallel(30, i -> accept(rider, offer));
        assertEquals(1, replies.stream().filter(r -> r.code == 200).count());
        assertEquals(29, replies.stream().filter(r -> r.code == 409).count());
        assertEquals(1, activeOrders(rider));
    }

    @Test
    void cancellingAndAcceptingAtOnceNeverDoBoth() throws Exception {
        int orders = 30;
        World world = world(orders, 1, orders, 2);
        String admin = adminToken();
        List<String> ids = inParallel(orders, i -> readyOrder(world, i));
        List<Object[]> offers = new ArrayList<>();
        for (String id : ids) {
            offers.add(awaitAnyOffer(world.riders, id));
        }
        List<Reply> replies = inParallel(orders * 2, i -> i % 2 == 0
                ? accept((Actor) offers.get(i / 2)[0], (String) offers.get(i / 2)[1])
                : call("POST", "/api/orders/" + ids.get(i / 2) + "/status", admin,
                        "{\"status\":\"CANCELLED\"}"));
        for (int i = 0; i < orders; i++) {
            assertEquals(200, replies.get(i * 2 + 1).code);
            assertEquals(0, count("SELECT count(*) FROM order_assignments "
                    + "WHERE order_id = ? AND released_at IS NULL", ids.get(i)));
        }
    }

    @Test
    void ordersInParallelNeverBreakTheRules() throws Exception {
        int riders = 15;
        int capacity = 2;
        int orders = 40;
        World world = world(riders, 1, orders, capacity);
        List<String> ids = inParallel(orders, i -> readyOrder(world, i));

        // Riders accept every offer they see, several times at once.
        long deadline = System.currentTimeMillis() + 60_000;
        int assigned = 0;
        while (assigned < riders * capacity && System.currentTimeMillis() < deadline) {
            inParallel(riders * 2, i -> {
                Actor rider = world.riders.get(i % riders);
                for (String offer : offers(rider)) {
                    accept(rider, offer);
                }
                return null;
            });
            assigned = 0;
            for (Actor rider : world.riders) {
                int active = activeOrders(rider);
                assertTrue(active <= capacity, "rider over capacity: " + active);
                assigned += active;
            }
        }
        assertEquals(riders * capacity, assigned, "all capacity is used");

        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            int rows = count("SELECT count(*) FROM order_assignments WHERE order_id = ?", id);
            assertTrue(rows <= 1, "order given to two riders");
            if (rows == 1) {
                seen.add(id);
            }
        }
        assertEquals(assigned, seen.size());
    }

    // ---- helpers

    record Actor(String id, String token) {
    }

    record World(List<Actor> riders, List<Actor> restaurants, List<Actor> customers) {
    }

    record Reply(int code, Map<?, ?> body) {
        Object get(String key) {
            return body.get(key);
        }
    }

    interface Task<T> {
        T run(int index) throws Exception;
    }

    private World world(int riders, int restaurants, int customers, int capacity) throws Exception {
        Reply reply = call("POST", "/api/eval/actors", null, """
                {"riders": %d, "restaurants": %d, "customers": %d, "rider_capacity": %d,
                 "near": {"lat": %s, "lng": %s}}
                """.formatted(riders, restaurants, customers, capacity, lat, lng));
        assertEquals(200, reply.code, reply.toString());
        return new World(actors(reply, "riders"), actors(reply, "restaurants"),
                actors(reply, "customers"));
    }

    private static List<Actor> actors(Reply reply, String key) {
        List<Actor> actors = new ArrayList<>();
        for (Object item : (List<?>) reply.get(key)) {
            Map<?, ?> actor = (Map<?, ?>) item;
            actors.add(new Actor((String) actor.get("id"), (String) actor.get("token")));
        }
        return actors;
    }

    private String adminToken() throws Exception {
        String email = UUID.randomUUID() + "@test.local";
        call("POST", "/api/auth/register", null, "{\"name\":\"a\",\"email\":\"" + email
                + "\",\"password\":\"password1\"}");
        jdbc.update("UPDATE app_users SET role = 'ADMIN' WHERE email = ?", email);
        return (String) call("POST", "/api/auth/login", null, "{\"email\":\"" + email
                + "\",\"password\":\"password1\"}").get("token");
    }

    private String orderBody(Actor restaurant) {
        return """
                {"restaurantId": "%s", "total": 250.00,
                 "deliveryLatitude": %s, "deliveryLongitude": %s}
                """.formatted(restaurant.id, lat + 0.01, lng + 0.01);
    }

    private String placeOrder(Actor customer, Actor restaurant, String key) throws Exception {
        Reply reply = call("POST", "/api/orders", customer.token, orderBody(restaurant),
                "Idempotency-Key", key);
        assertEquals(201, reply.code, reply.toString());
        assertEquals("PLACED", reply.get("status"));
        return (String) reply.get("id");
    }

    private String readyOrder(World world, int customer) throws Exception {
        Actor restaurant = world.restaurants.get(0);
        String order = placeOrder(world.customers.get(customer), restaurant,
                UUID.randomUUID().toString());
        assertEquals(200, pay(order, UUID.randomUUID().toString()).code);
        assertEquals(200, status(restaurant, order, "ACCEPTED").code);
        assertEquals(200, status(restaurant, order, "READY").code);
        return order;
    }

    private Reply pay(String order, String eventId) throws Exception {
        String body = "{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\","
                + "\"data\":{\"order_id\":\"" + order + "\",\"amount\":250.00}}";
        long now = System.currentTimeMillis() / 1000;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("whsec_test".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = HexFormat.of().formatHex(
                mac.doFinal((now + "." + body).getBytes(StandardCharsets.UTF_8)));
        return call("POST", "/api/payments/webhook", null, body,
                "X-Signature", "t=" + now + ",v1=" + signature);
    }

    private Reply status(Actor actor, String order, String status) throws Exception {
        return call("POST", "/api/orders/" + order + "/status", actor.token,
                "{\"status\":\"" + status + "\"}");
    }

    private void ping(Actor rider, double latitude, double longitude) throws Exception {
        assertEquals(200, call("POST", "/api/riders/" + rider.id + "/location", rider.token,
                "{\"lat\":" + latitude + ",\"lng\":" + longitude + "}").code);
    }

    /** Sets when the riders last pinged, without waiting for real time to pass. */
    private void seen(List<Actor> riders, long millis) {
        riders.forEach(rider -> redis.opsForZSet().add("riders:last_seen", rider.id, millis));
    }

    private List<String> offers(Actor rider) throws Exception {
        return offerList(rider).stream().map(o -> (String) o.get("offer_id")).toList();
    }

    private List<Map<?, ?>> offerList(Actor rider) throws Exception {
        List<Map<?, ?>> offers = new ArrayList<>();
        for (Object item : (List<?>) call("GET", "/api/riders/" + rider.id + "/offers",
                rider.token, null).get("offers")) {
            offers.add((Map<?, ?>) item);
        }
        return offers;
    }

    private Reply accept(Actor rider, String offer) throws Exception {
        return call("POST", "/api/riders/" + rider.id + "/offers/" + offer + "/accept",
                rider.token, "");
    }

    private Reply decline(Actor rider, String offer) throws Exception {
        return call("POST", "/api/riders/" + rider.id + "/offers/" + offer + "/decline",
                rider.token, "");
    }

    private String awaitOffer(Actor rider, String order, int seconds) throws Exception {
        return await("offer", seconds, () -> findOffer(rider, order));
    }

    private Object[] awaitAnyOffer(List<Actor> riders, String order) throws Exception {
        return await("offer to any rider", 8, () -> {
            for (Actor rider : riders) {
                String offer = findOffer(rider, order);
                if (offer != null) {
                    return new Object[]{rider, offer};
                }
            }
            return null;
        });
    }

    private String findOffer(Actor rider, String order) {
        try {
            for (Map<?, ?> offer : offerList(rider)) {
                if (order.equals(offer.get("order_id"))) {
                    return (String) offer.get("offer_id");
                }
            }
            return null;
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static <T> T await(String what, int seconds, Supplier<T> check) throws Exception {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            T value = check.get();
            if (value != null) {
                return value;
            }
            Thread.sleep(50);
        }
        return fail("Timed out waiting for " + what);
    }

    private Object track(Actor customer, String order, ConcurrentLinkedQueue<Map<?, ?>> events)
            throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        uri("/api/orders/" + order + "/track?access_token=" + customer.token))
                .header("Accept", "text/event-stream").build();
        http.send(request, HttpResponse.BodyHandlers.ofLines()).body()
                .filter(line -> line.startsWith("data:"))
                .forEach(line -> events.add(json.readValue(line.substring(5), Map.class)));
        return null;
    }

    private int activeOrders(Actor rider) {
        return count("SELECT count(*) FROM order_assignments "
                + "WHERE rider_id = ? AND released_at IS NULL", rider.id);
    }

    private int count(String sql, String id) {
        return jdbc.queryForObject(sql, Integer.class, UUID.fromString(id));
    }

    private static <T> List<T> inParallel(int count, Task<T> task) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(count)) {
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                Callable<T> job = () -> {
                    start.await();
                    return task.run(index);
                };
                futures.add(pool.submit(job));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get());
            }
            return results;
        }
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private Reply call(String method, String path, String token, String body, String... headers)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .method(method, body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (headers.length > 0) {
            request.headers(headers);
        }
        HttpResponse<String> response =
                http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        return new Reply(response.statusCode(), json.readValue(response.body(), Map.class));
    }
}
