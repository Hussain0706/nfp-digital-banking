package com.meridian.bank.auth.event;

import com.meridian.bank.auth.entity.OtpPurpose;

public record OtpEmailRequestedEvent(
        String recipientEmail,
        String firstName,
        String otpCode,
        OtpPurpose purpose,
        long validMinutes
) {
}
