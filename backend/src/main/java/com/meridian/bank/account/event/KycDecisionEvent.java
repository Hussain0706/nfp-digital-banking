package com.meridian.bank.account.event;

import com.meridian.bank.account.entity.KycReviewStatus;

public record KycDecisionEvent(
        Long customerUserId,
        String customerEmail,
        String firstName,
        KycReviewStatus decision,
        String reason
) {
}
