package com.meridian.bank.account.dto;

import com.meridian.bank.account.entity.AccountStatus;

public record AccountStatusHistoryResponse(
        AccountStatus previousStatus,
        AccountStatus newStatus,
        String reason,
        String changedAt
) {
}
