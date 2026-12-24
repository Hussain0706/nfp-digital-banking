package com.meridian.bank.auth.dto;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.auth.entity.KycStatus;

import java.util.List;

public record ProfileResponse(
        String publicId,
        String emailMasked,
        String firstName,
        String lastName,
        String phone,
        String phoneMasked,
        String dateOfBirth,
        String addressLine,
        String city,
        String state,
        String postalCode,
        KycStatus kycStatus,
        boolean pinSet,
        boolean pinLocked,
        String pinUpdatedAt,
        String lastLoginAt,
        List<String> roles,
        List<SecurityEventItem> recentSecurityEvents
) {
    public record SecurityEventItem(
            String action,
            AuditOutcome outcome,
            String ipAddress,
            String reason,
            String createdAt
    ) {
    }
}
