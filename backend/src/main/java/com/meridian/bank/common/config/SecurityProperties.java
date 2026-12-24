package com.meridian.bank.common.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        String jwtSecret,
        long accessTtlSeconds,
        long refreshTtlSeconds,
        boolean cookieSecure,
        boolean rateLimitEnabled
) {
}
