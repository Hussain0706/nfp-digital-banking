package com.meridian.bank.auth.dto;

import java.util.List;

public record AuthTokenResponse(
        String accessToken,
        String tokenType,
        long expiresInSeconds,
        UserSummaryResponse user
) {
    public record UserSummaryResponse(
            String publicId,
            String emailMasked,
            String firstName,
            String lastName,
            List<String> roles,
            String lastLoginAt
    ) {
    }
}
