package com.meridian.bank.account.dto;

import com.meridian.bank.account.entity.UnfreezeRequestStatus;

public record UnfreezeRequestResponse(
        String publicId,
        String accountPublicId,
        String accountNumberMasked,
        String customerEmailMasked,
        String requestedByEmailMasked,
        String reason,
        UnfreezeRequestStatus status,
        String decidedByEmailMasked,
        String decisionNote,
        String decidedAt,
        String createdAt
) {
}
