package com.meridian.bank.notification.dto;

public record NotificationResponse(
        String publicId,
        String eventType,
        String title,
        String message,
        boolean read,
        String createdAt
) {
}
