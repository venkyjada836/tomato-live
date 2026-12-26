package com.tomato.assignment;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrderAssignmentRepository
        extends JpaRepository<OrderAssignment, UUID> {

    long countByRiderIdAndReleasedAtIsNull(UUID riderId);

    boolean existsByOrderIdAndReleasedAtIsNull(UUID orderId);

    Optional<OrderAssignment> findFirstByOrderIdOrderByAssignedAtDesc(UUID orderId);

    Optional<OrderAssignment> findFirstByOrderIdAndReleasedAtIsNullOrderByAssignedAtDesc(
            UUID orderId
    );
}