package com.tomato.support;

import com.tomato.common.Errors;
import com.tomato.ops.DelayReason;
import com.tomato.order.Order;
import com.tomato.order.OrderAccess;
import com.tomato.order.OrderRepository;
import com.tomato.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class SupportService {

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");
    private static final Pattern WHY_LATE = Pattern.compile(
            "\\b(late|delay\\w*|why|slow|long|stuck|waiting)\\b");

    private final OrderRepository orderRepository;
    private final OrderAccess orderAccess;
    private final SupportTools tools;
    private final SupportModel model;

    public SupportService(
            OrderRepository orderRepository,
            OrderAccess orderAccess,
            SupportTools tools,
            SupportModel model
    ) {
        this.orderRepository = orderRepository;
        this.orderAccess = orderAccess;
        this.tools = tools;
        this.model = model;
    }

    // Not transactional: a database connection must not be held during the model call.
    public SupportResponse answer(CurrentUser user, SupportRequest request) {
        UUID orderId = findOrder(user, request).getId();

        List<String> used = new ArrayList<>();
        Optional<String> modelAnswer = model.answer(orderId, request.question(), used);

        // Read after the model call, so the reply is checked against the newest status.
        Map<String, Object> order = tools.call(SupportTools.ORDER_STATUS, orderId, used);
        String status = String.valueOf(order.get("status"));
        boolean paid = !"PENDING".equals(order.get("payment_status"));
        Map<String, Object> delay = tools.call(SupportTools.DELAY_REASON, orderId, used);
        DelayReason reason = DelayReason.valueOf(String.valueOf(delay.get("reason")));

        String answer = modelAnswer
                .filter(text -> !StatusGuard.contradicts(text, status))
                .orElse(null);
        String source = answer == null ? "rules" : "ai";
        if (answer == null) {
            answer = ruleAnswer(orderId, request.question(), status, paid, delay, used);
        }
        return new SupportResponse(orderId, status, answer, reason, used, source);
    }

    private Order findOrder(CurrentUser user, SupportRequest request) {
        UUID orderId = request.orderId();
        if (orderId == null) {
            Matcher inText = UUID_PATTERN.matcher(request.question());
            if (inText.find()) {
                orderId = UUID.fromString(inText.group());
            }
        }
        Order order = (orderId == null
                ? orderRepository.findFirstByCustomerIdOrderByCreatedAtDesc(user.id())
                : orderRepository.findById(orderId))
                .orElseThrow(() -> Errors.notFound("Order not found"));
        orderAccess.requireView(order, user.id(), user.role());
        return order;
    }

    private String ruleAnswer(
            UUID orderId, String question, String status, boolean paid,
            Map<String, Object> delay, List<String> used
    ) {
        Map<String, Object> live = tools.call(SupportTools.LIVE_TRACKING, orderId, used);
        boolean assigned = Boolean.TRUE.equals(live.get("rider_assigned"));
        String answer = switch (status) {
            case "PLACED" -> "Your order is placed and waiting for "
                    + (paid ? "the restaurant to accept it." : "payment to be confirmed.");
            case "ACCEPTED" -> "The restaurant has accepted your order and is preparing it.";
            case "READY" -> assigned
                    ? "Your food is ready and a rider is assigned to collect it."
                    : "Your food is ready and we are finding a rider for it.";
            case "PICKED_UP" -> "The rider has your food and is on the way to you.";
            case "DELIVERED" -> "Your order has been delivered.";
            case "CANCELLED" -> "Your order was cancelled.";
            default -> "Your order status is " + status + ".";
        };

        boolean open = !"DELIVERED".equals(status) && !"CANCELLED".equals(status);
        if (WHY_LATE.matcher(question.toLowerCase(Locale.ROOT)).find()
                && !"CANCELLED".equals(status)) {
            boolean late = Boolean.TRUE.equals(delay.get("late"));
            answer += late
                    ? " It is running late: " + delay.get("explanation")
                    : " It is not running late: every step so far is within its usual time.";
            if (late && !open) {
                answer = "Your order has been delivered. It was late: " + delay.get("explanation");
            }
        }
        if (open && live.get("eta_minutes") != null) {
            answer += " Estimated time to delivery: " + live.get("eta_minutes") + " min.";
        }
        return answer;
    }
}
