package com.meridian.bank.account.dto;

import com.meridian.bank.auth.entity.KycStatus;
import com.meridian.bank.auth.entity.UserStatus;

import java.util.List;

public record EmployeeCustomerSummaryResponse(
        String userPublicId,
        String firstName,
        String lastName,
        String emailMasked,
        String phoneMasked,
        KycStatus kycStatus,
        UserStatus userStatus,
        int accountCount,
        String createdAt
) {
    public record CustomerDetailResponse(
            String userPublicId,
            String firstName,
            String lastName,
            String emailMasked,
            String phoneMasked,
            String city,
            String state,
            KycStatus kycStatus,
            UserStatus userStatus,
            String lastLoginAt,
            List<AccountResponse> accounts
    ) {
    }
}
