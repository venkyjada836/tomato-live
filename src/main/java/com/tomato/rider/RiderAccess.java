package com.tomato.rider;

import com.tomato.common.Errors;
import com.tomato.security.CurrentUser;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Lets a rider act only as themselves; admins may act for any rider. */
@Component
public class RiderAccess {

    // A rider never changes login, so pings do not need a database read each time.
    private final Map<UUID, UUID> userIdByRiderId = new ConcurrentHashMap<>();
    private final JdbcTemplate jdbc;

    public RiderAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void requireSelfOrAdmin(UUID riderId, Authentication authentication) {
        UUID ownerId = userIdByRiderId.get(riderId);
        if (ownerId == null) {
            List<UUID> found = jdbc.query(
                    "SELECT user_id FROM riders WHERE id = ?",
                    (rs, row) -> rs.getObject("user_id", UUID.class),
                    riderId
            );
            if (found.isEmpty()) {
                throw Errors.notFound("Rider not found");
            }
            ownerId = found.get(0);
            userIdByRiderId.put(riderId, ownerId);
        }
        CurrentUser user = CurrentUser.of(authentication);
        if (!user.isAdmin() && !ownerId.equals(user.id())) {
            throw Errors.forbidden("You can only act as your own rider profile");
        }
    }
}
