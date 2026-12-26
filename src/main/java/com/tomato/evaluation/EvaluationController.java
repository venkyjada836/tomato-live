
package com.tomato.evaluation;

import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import com.tomato.rider.RiderLocationService;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.security.JwtService;
import com.tomato.user.User;
import com.tomato.user.UserRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.*;

@RestController
@RequestMapping("/api/eval")
public class EvaluationController {

    private final UserRepository userRepository;
    private final RiderRepository riderRepository;
    private final RiderLocationService riderLocationService;
    private final RestaurantRepository restaurantRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    @Value("${app.evaluation.enabled:false}")
    private boolean evaluationEnabled;

    public EvaluationController(
            UserRepository userRepository,
            RiderRepository riderRepository,
            RiderLocationService riderLocationService,
            RestaurantRepository restaurantRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {

        this.userRepository = userRepository;
        this.riderRepository = riderRepository;
        this.riderLocationService = riderLocationService;
        this.restaurantRepository = restaurantRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @PostMapping("/actors")
    @Transactional
    public Map<String, Object> createActors(
            @RequestBody Map<String, Object> request) {

        if (!evaluationEnabled) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Evaluation endpoint is disabled");
        }

        int riderCount = getCount(request, "riders");
        int restaurantCount = getCount(request, "restaurants");
        int customerCount = getCount(request, "customers");

        int capacity = request.containsKey("rider_capacity")
                ? ((Number) request.get("rider_capacity")).intValue()
                : 2;

        if (capacity < 1 || capacity > 20) {
            throw new IllegalArgumentException(
                    "rider_capacity must be between 1 and 20");
        }

        double latitude = 12.9716;
        double longitude = 77.5946;

        Object nearObject = request.get("near");

        if (nearObject instanceof Map<?, ?> near) {
            if (near.get("lat") instanceof Number lat) {
                latitude = lat.doubleValue();
            }

            if (near.get("lng") instanceof Number lng) {
                longitude = lng.doubleValue();
            }
        }

        if (latitude < -90 || latitude > 90
                || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException(
                    "Invalid latitude or longitude");
        }

        Map<String, Object> result = new LinkedHashMap<>();

        List<Map<String, Object>> riders = new ArrayList<>();
        List<Map<String, Object>> restaurants = new ArrayList<>();
        List<Map<String, Object>> customers = new ArrayList<>();

        // Create customers
        for (int i = 0; i < customerCount; i++) {
            User user = createUser("CUSTOMER");
            customers.add(actorResponse(user));
        }

        // Create restaurants and their login users
        for (int i = 0; i < restaurantCount; i++) {

            User user = createUser("RESTAURANT");

            Restaurant restaurant = new Restaurant();
            restaurant.setId(UUID.randomUUID());
            restaurant.setName("Evaluation Restaurant " + (i + 1));
            restaurant.setLatitude(latitude);
            restaurant.setLongitude(longitude);

            Restaurant saved = restaurantRepository.save(restaurant);

            restaurants.add(Map.of(
                    "id", saved.getId().toString(),
                    "token", jwtService.generateToken(
                            user.getId(),
                            user.getEmail(),
                            user.getRole())
            ));
        }

        // Create riders and their rider profiles
        for (int i = 0; i < riderCount; i++) {

            User user = createUser("RIDER");

            Rider rider = new Rider();
            rider.setUser(user);
            rider.setCapacity(capacity);
            rider.setAvailable(true);

            Rider saved = riderRepository.save(rider);

            // Evaluation actors must be immediately dispatch-testable. Seed each
            // rider at the requested evaluation area and refresh last_seen_at.
            // Normal rider location updates still use the authenticated endpoint.
            riderLocationService.updateLocation(saved.getId(), latitude, longitude);

            riders.add(Map.of(
                    "id", saved.getId().toString(),
                    "token", jwtService.generateToken(
                            user.getId(),
                            user.getEmail(),
                            user.getRole()),
                    "capacity", saved.getCapacity()
            ));
        }

        result.put("riders", riders);
        result.put("restaurants", restaurants);
        result.put("customers", customers);

        return result;
    }

    private User createUser(String role) {

        String uniqueId = UUID.randomUUID().toString();

        User user = new User();
        user.setName("Evaluation " + role);
        user.setEmail(uniqueId + "@tomato-test.local");
        user.setPasswordHash(
                passwordEncoder.encode(UUID.randomUUID().toString()));
        user.setRole(role);

        return userRepository.save(user);
    }

    private Map<String, Object> actorResponse(User user) {

        return Map.of(
                "id", user.getId().toString(),
                "token", jwtService.generateToken(
                        user.getId(),
                        user.getEmail(),
                        user.getRole())
        );
    }

    private int getCount(Map<String, Object> request, String key) {

        if (!request.containsKey(key)) {
            return 0;
        }

        Object value = request.get(key);

        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(
                    key + " must be a number");
        }

        int count = number.intValue();

        if (count < 0 || count > 200) {
            throw new IllegalArgumentException(
                    key + " count must be between 0 and 200");
        }

        return count;
    }
}
