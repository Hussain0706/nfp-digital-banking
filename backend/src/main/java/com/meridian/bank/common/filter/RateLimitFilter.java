package com.meridian.bank.common.filter;

import com.meridian.bank.common.config.SecurityProperties;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.exception.GlobalExceptionHandler;
import com.meridian.bank.common.util.MaskingUtil;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import io.github.bucket4j.ConsumptionProbe;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private final SecurityProperties securityProperties;
    private final ObjectMapper objectMapper;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public RateLimitFilter(SecurityProperties securityProperties, ObjectMapper objectMapper) {
        this.securityProperties = securityProperties;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!securityProperties.rateLimitEnabled() || !HttpMethod.POST.matches(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = request.getRequestURI();
        Bucket bucket = resolveBucket(path, request);
        if (bucket == null) {
            filterChain.doFilter(request, response);
            return;
        }

        ConsumptionProbe probe = bucket.tryConsumeAndReturnRemaining(1);
        if (probe.isConsumed()) {
            response.setHeader("X-Rate-Limit-Remaining", String.valueOf(probe.getRemainingTokens()));
            filterChain.doFilter(request, response);
            return;
        }

        long retryAfterSeconds = Math.max(1L, TimeUnit.NANOSECONDS.toSeconds(probe.getNanosToWaitForRefill()));
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);

        ProblemDetail problem = GlobalExceptionHandler.buildProblem(
                HttpStatus.TOO_MANY_REQUESTS,
                ErrorCode.RATE_LIMIT_EXCEEDED,
                "Too many requests. Please wait " + retryAfterSeconds + " seconds before trying again.",
                null
        );
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    private Bucket resolveBucket(String path, HttpServletRequest request) {
        String clientIp = MaskingUtil.extractClientIp(request);
        if ("/api/v1/auth/login".equals(path)) {
            return buckets.computeIfAbsent("login:" + clientIp, k -> createBucket(5, Duration.ofMinutes(1)));
        }
        if ("/api/v1/auth/resend-otp".equals(path) || "/api/v1/auth/forgot-password".equals(path)) {
            return buckets.computeIfAbsent("otp:" + clientIp, k -> createBucket(3, Duration.ofMinutes(10)));
        }
        if ("/api/v1/transfers".equals(path)) {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            String principalKey = (auth != null && auth.isAuthenticated()) ? auth.getName() : clientIp;
            return buckets.computeIfAbsent("transfer:" + principalKey, k -> createBucket(10, Duration.ofMinutes(1)));
        }
        return null;
    }

    private Bucket createBucket(long capacity, Duration refillWindow) {
        Bandwidth limit = Bandwidth.builder()
                .capacity(capacity)
                .refillIntervally(capacity, refillWindow)
                .build();
        return Bucket.builder().addLimit(limit).build();
    }

    // Allows integration tests to reset in-memory token buckets between test cases.
    public void clearBuckets() {
        buckets.clear();
    }
}
