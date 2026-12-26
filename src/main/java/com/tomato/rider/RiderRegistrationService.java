package com.tomato.rider;

import com.tomato.user.User;
import com.tomato.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RiderRegistrationService {

    private final RiderRepository riderRepository;
    private final UserRepository userRepository;

    public RiderRegistrationService(
            RiderRepository riderRepository,
            UserRepository userRepository) {
        this.riderRepository = riderRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public Rider registerRider(RiderRegistrationRequest request) {

        User user = userRepository.findById(request.userId())
                .orElseThrow(() ->
                        com.tomato.common.Errors.notFound("User not found"));

        if (!"RIDER".equals(user.getRole())) {
            throw com.tomato.common.Errors.conflict(
                    "User must have the RIDER role");
        }

        if (riderRepository.existsByUserId(user.getId())) {
            throw com.tomato.common.Errors.conflict(
                    "Rider profile already exists for this user");
        }

        int capacity = request.capacity() == null
                ? 2
                : request.capacity();

        Rider rider = new Rider();
        rider.setUser(user);
        rider.setCapacity(capacity);
        rider.setAvailable(true);

        return riderRepository.save(rider);
    }
}