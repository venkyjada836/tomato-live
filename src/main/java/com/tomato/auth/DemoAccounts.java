package com.tomato.auth;

import com.tomato.user.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Creates the test logins listed in the README when DEMO_PASSWORD is set.
 * The password is public, so there is no admin among them.
 */
@Component
public class DemoAccounts implements ApplicationRunner {

    private final AuthService authService;
    private final UserRepository userRepository;
    private final String password;

    public DemoAccounts(
            AuthService authService,
            UserRepository userRepository,
            @Value("${app.demo.password:}") String password
    ) {
        this.authService = authService;
        this.userRepository = userRepository;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (password.isBlank()) {
            return;
        }
        create("Demo Customer", "customer@tomato.demo", "CUSTOMER", null, null);
        create("Demo Restaurant", "restaurant@tomato.demo", "RESTAURANT", 12.9716, 77.5946);
        create("Demo Rider", "rider@tomato.demo", "RIDER", null, null);
    }

    private void create(String name, String email, String role, Double latitude, Double longitude) {
        if (!userRepository.existsByEmail(email)) {
            authService.register(new RegisterRequest(
                    name, email, password, role, latitude, longitude, null));
        }
    }
}
