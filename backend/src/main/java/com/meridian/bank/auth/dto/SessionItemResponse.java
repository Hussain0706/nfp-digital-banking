package com.meridian.bank.auth.dto;

public record SessionItemResponse(
        Long id,
        String deviceInfo,
        String createdAt,
        String expiresAt,
        boolean currentSession
) {
}
