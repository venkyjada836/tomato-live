package com.tomato.order;

import com.tomato.assignment.OrderAssignmentRepository;
import com.tomato.common.Errors;
import com.tomato.restaurant.RestaurantRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Who may see or act on an order: its customer, its restaurant, its rider, or an admin. */
@Component
public class OrderAccess {

    private final RestaurantRepository restaurantRepository;
    private final OrderAssignmentRepository assignmentRepository;

    public OrderAccess(
            RestaurantRepository restaurantRepository,
            OrderAssignmentRepository assignmentRepository
    ) {
        this.restaurantRepository = restaurantRepository;
        this.assignmentRepository = assignmentRepository;
    }

    public void requireView(Order order, UUID userId, String role) {
        boolean allowed = switch (role) {
            case "ADMIN" -> true;
            case "CUSTOMER" -> order.getCustomerId().equals(userId);
            case "RESTAURANT" -> ownsRestaurant(order, userId);
            case "RIDER" -> assignmentRepository
                    .findFirstByOrderIdOrderByAssignedAtDesc(order.getId())
                    .map(a -> a.getRider().getUser().getId().equals(userId))
                    .orElse(false);
            default -> false;
        };
        if (!allowed) {
            throw Errors.forbidden("You are not allowed to access this order");
        }
    }

    public boolean ownsRestaurant(Order order, UUID userId) {
        return restaurantRepository.findById(order.getRestaurantId())
                .map(restaurant -> userId.equals(restaurant.getOwnerUserId()))
                .orElse(false);
    }
}
