package com.meridian.bank.notification.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public final class NotificationPreferenceDtos {

    private NotificationPreferenceDtos() {
    }

    public record NotificationPreferenceItem(
            String eventType,
            String label,
            boolean inAppEnabled,
            boolean emailEnabled
    ) {
    }

    public record PreferenceUpdateEntry(
            @NotBlank(message = "Event type is required.")
            String eventType,
            boolean inAppEnabled,
            boolean emailEnabled
    ) {
    }

    public record UpdateNotificationPreferencesRequest(
            @NotEmpty(message = "At least one preference entry is required.")
            List<@Valid PreferenceUpdateEntry> preferences
    ) {
    }
}
