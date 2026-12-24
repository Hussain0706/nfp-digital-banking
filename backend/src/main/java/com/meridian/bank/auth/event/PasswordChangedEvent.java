package com.meridian.bank.auth.event;

public record PasswordChangedEvent(
        Long userId,
        String recipientEmail,
        String firstName,
        String actionLabel
) {
}
