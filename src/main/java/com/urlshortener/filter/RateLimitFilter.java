package com.urlshortener.filter;

import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.urlshortener.dto.ErrorResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
@Slf4j
public class RateLimitFilter extends OncePerRequestFilter {

    @Value("${app.rate-limit.anonymous-capacity:10}")
    private int anonymousCapacity;

    @Value("${app.rate-limit.anonymous-refill-minutes:1}")
    private int anonymousRefillMinutes;

    @Value("${app.rate-limit.authenticated-capacity:100}")
    private int authenticatedCapacity;

    @Value("${app.rate-limit.authenticated-refill-minutes:1}")
    private int authenticatedRefillMinutes;

    private final ObjectMapper objectMapper;

    // In-memory bucket store: key = IP or email
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // Only rate-limit the shorten endpoint
        return !"POST".equalsIgnoreCase(request.getMethod())
                || !request.getRequestURI().equals("/api/shorten");
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean authenticated = auth != null && auth.isAuthenticated()
                && !(auth.getPrincipal() instanceof String s && s.equals("anonymousUser"));

        String bucketKey = authenticated
                ? "user:" + auth.getName()
                : "ip:" + getClientIp(request);

        Bucket bucket = buckets.computeIfAbsent(bucketKey, k -> createBucket(authenticated));

        if (bucket.tryConsume(1)) {
            filterChain.doFilter(request, response);
        } else {
            log.warn("Rate limit exceeded for: {}", bucketKey);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(objectMapper.writeValueAsString(
                ErrorResponse.of(429, "Too Many Requests",
                    "Rate limit exceeded. Max " + (authenticated ? authenticatedCapacity : anonymousCapacity)
                    + " requests per " + anonymousRefillMinutes + " minute(s).")
            ));
        }
    }

    private Bucket createBucket(boolean authenticated) {
        int capacity = authenticated ? authenticatedCapacity : anonymousCapacity;
        int minutes  = authenticated ? authenticatedRefillMinutes : anonymousRefillMinutes;

        Bandwidth limit = Bandwidth.simple(capacity, Duration.ofMinutes(minutes));
        return Bucket.builder().addLimit(limit).build();
    }

    private String getClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
