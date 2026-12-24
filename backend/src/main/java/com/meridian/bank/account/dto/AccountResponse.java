package com.meridian.bank.account.dto;

import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;

import java.util.List;

public record AccountResponse(
        String publicId,
        String accountNumberMasked,
        String ifscCode,
        String branchName,
        AccountType accountType,
        AccountStatus status,
        String balance,
        String minimumBalance,
        String openedAt,
        String closedAt,
        String createdAt,
        List<AccountStatusHistoryResponse> statusHistory
) {
}
