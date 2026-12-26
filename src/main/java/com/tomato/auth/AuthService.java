package com.tomato.auth;

import com.tomato.common.Errors;
import com.tomato.restaurant.Restaurant;
import com.tomato.restaurant.RestaurantRepository;
import com.tomato.rider.Rider;
import com.tomato.rider.RiderRepository;
import com.tomato.security.JwtService;
import com.tomato.user.User;
import com.tomato.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final RiderRepository riderRepository;
    private final RestaurantRepository restaurantRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            RiderRepository riderRepository,
            RestaurantRepository restaurantRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.userRepository = userRepository;
        this.riderRepository = riderRepository;
        this.restaurantRepository = restaurantRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String role = request.role() == null ? "CUSTOMER" : request.role();
        if ("RESTAURANT".equals(role)
                && (request.latitude() == null || request.longitude() == null)) {
            throw Errors.badRequest("A restaurant needs latitude and longitude");
        }

        String email = normalize(request.email());
        if (userRepository.existsByEmail(email)) {
            throw Errors.conflict("Email is already registered");
        }

        User user = new User();
        user.setName(request.name().trim());
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setRole(role);
        User savedUser = userRepository.saveAndFlush(user);

        UUID profileId = switch (role) {
            case "RIDER" -> {
                Rider rider = new Rider();
                rider.setUser(savedUser);
                rider.setCapacity(request.capacity() == null ? 2 : request.capacity());
                yield riderRepository.save(rider).getId();
            }
            case "RESTAURANT" -> {
                Restaurant restaurant = new Restaurant();
                restaurant.setId(UUID.randomUUID());
                restaurant.setOwnerUserId(savedUser.getId());
                restaurant.setName(savedUser.getName());
                restaurant.setLatitude(request.latitude());
                restaurant.setLongitude(request.longitude());
                yield restaurantRepository.save(restaurant).getId();
            }
            default -> null;
        };
        return response(savedUser, profileId);
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(normalize(request.email()))
                .filter(found -> passwordEncoder.matches(
                        request.password(), found.getPasswordHash()))
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Invalid email or password"));

        UUID profileId = switch (user.getRole()) {
            case "RIDER" -> riderRepository.findByUserId(user.getId())
                    .map(Rider::getId).orElse(null);
            case "RESTAURANT" -> restaurantRepository
                    .findFirstByOwnerUserIdOrderByCreatedAtDesc(user.getId())
                    .map(Restaurant::getId).orElse(null);
            default -> null;
        };
        return response(user, profileId);
    }

    private AuthResponse response(User user, UUID profileId) {
        return new AuthResponse(
                jwtService.generateToken(user.getId(), user.getEmail(), user.getRole()),
                "Bearer",
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                profileId
        );
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
