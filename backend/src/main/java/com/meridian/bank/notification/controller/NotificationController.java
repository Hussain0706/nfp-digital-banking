package com.meridian.bank.notification.controller;

import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.NotificationPreferenceItem;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.UpdateNotificationPreferencesRequest;
import com.meridian.bank.notification.dto.NotificationResponse;
import com.meridian.bank.notification.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "In-app customer and staff notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List paginated notifications for the current user")
    public ResponseEntity<Page<NotificationResponse>> list(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(notificationService.listMyNotifications(principal.getUserId(), unreadOnly, page, size));
    }

    @GetMapping("/unread-count")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get unread notification count for header badge")
    public ResponseEntity<Map<String, Long>> unreadCount(@AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(Map.of("unreadCount", notificationService.getUnreadCount(principal.getUserId())));
    }

    @PatchMapping("/{publicId}/read")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark one notification as read")
    public ResponseEntity<NotificationResponse> markRead(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId) {
        return ResponseEntity.ok(notificationService.markRead(principal.getUserId(), publicId));
    }

    @PatchMapping("/read-all")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Mark all unread notifications as read")
    public ResponseEntity<MessageResponse> markAllRead(@AuthenticationPrincipal BankUserPrincipal principal) {
        int updated = notificationService.markAllRead(principal.getUserId());
        return ResponseEntity.ok(new MessageResponse("Marked " + updated + " notification(s) as read."));
    }

    @GetMapping("/preferences")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Get notification preferences per event type")
    public ResponseEntity<List<NotificationPreferenceItem>> getPreferences(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(notificationService.getPreferences(principal.getUserId()));
    }

    @PutMapping("/preferences")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Update in-app and email notification preferences per event type")
    public ResponseEntity<List<NotificationPreferenceItem>> updatePreferences(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody UpdateNotificationPreferencesRequest request) {
        return ResponseEntity.ok(notificationService.updatePreferences(principal.getUserId(), request));
    }
}
