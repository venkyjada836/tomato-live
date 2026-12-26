package com.tomato.ratelimit;

import com.tomato.common.ApiErrorWriter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Fixed one-minute window per caller, counted in Redis so all instances share it.
 * Login and registration have a lower limit per IP. The signed payment webhook is exempt.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

    private final StringRedisTemplate redisTemplate;
    private final ApiErrorWriter errorWriter;
    private final boolean enabled;
    private final int perMinute;
    private final int authPerMinute;

    public RateLimitFilter(
            StringRedisTemplate redisTemplate,
            ApiErrorWriter errorWriter,
            @Value("${app.rate-limit.enabled}") boolean enabled,
            @Value("${app.rate-limit.per-minute}") int perMinute,
            @Value("${app.rate-limit.auth-per-minute}") int authPerMinute
    ) {
        this.redisTemplate = redisTemplate;
        this.errorWriter = errorWriter;
        this.enabled = enabled;
        this.perMinute = perMinute;
        this.authPerMinute = authPerMinute;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!enabled || !path.startsWith("/api/") || path.equals("/api/payments/webhook")) {
            filterChain.doFilter(request, response);
            return;
        }

        boolean authPath = path.startsWith("/api/auth/");
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        String caller = authPath || user == null
                ? "ip:" + request.getRemoteAddr()
                : "user:" + user.getName();
        long now = System.currentTimeMillis();
        String key = "ratelimit:" + (authPath ? "auth:" : "api:") + caller + ":" + now / 60_000;

        if (count(key) > (authPath ? authPerMinute : perMinute)) {
            response.setHeader("Retry-After", String.valueOf(60 - (now / 1000) % 60));
            errorWriter.write(request, response, HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests, try again shortly");
            return;
        }
        filterChain.doFilter(request, response);
    }

    private long count(String key) {
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1) {
                redisTemplate.expire(key, Duration.ofMinutes(2));
            }
            return count == null ? 0 : count;
        } catch (RuntimeException exception) {
            // A Redis outage must not turn into a full API outage.
            log.warn("Rate limit check skipped: {}", exception.getMessage());
            return 0;
        }
    }
}
