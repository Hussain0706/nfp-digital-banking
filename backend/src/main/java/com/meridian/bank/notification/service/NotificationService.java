package com.meridian.bank.notification.service;

import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.NotificationPreferenceItem;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.PreferenceUpdateEntry;
import com.meridian.bank.notification.dto.NotificationPreferenceDtos.UpdateNotificationPreferencesRequest;
import com.meridian.bank.notification.dto.NotificationResponse;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.entity.NotificationPreference;
import com.meridian.bank.notification.repository.NotificationPreferenceRepository;
import com.meridian.bank.notification.repository.NotificationRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class NotificationService {

    private static final Map<String, String> SUPPORTED_EVENT_TYPES = new LinkedHashMap<>();

    static {
        SUPPORTED_EVENT_TYPES.put("TRANSACTION_POSTED", "Deposits, withdrawals & transfer alerts");
        SUPPORTED_EVENT_TYPES.put("SECURITY_ALERT", "PIN, password & sign-in security alerts");
        SUPPORTED_EVENT_TYPES.put("SCHEDULED_TRANSFER_FAILED", "Standing instruction failure notices");
        SUPPORTED_EVENT_TYPES.put("FIXED_DEPOSIT_SETTLED", "Fixed deposit maturity & closure notices");
        SUPPORTED_EVENT_TYPES.put("ACCOUNT_STATUS", "KYC, freeze & unfreeze updates");
    }

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final UserRepository userRepository;

    public NotificationService(
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository,
            UserRepository userRepository) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> listMyNotifications(Long userId, boolean unreadOnly, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50));
        Page<Notification> result = unreadOnly
                ? notificationRepository.findByUserIdAndReadFalseOrderByCreatedAtDesc(userId, pageable)
                : notificationRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable);
        return result.map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(Long userId) {
        return notificationRepository.countByUserIdAndReadFalse(userId);
    }

    @Transactional
    public NotificationResponse markRead(Long userId, String publicId) {
        Notification notification = notificationRepository.findByPublicIdAndUserId(publicId, userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Notification not found."
                ));
        notification.markAsRead();
        return toResponse(notificationRepository.save(notification));
    }

    @Transactional
    public int markAllRead(Long userId) {
        return notificationRepository.markAllReadByUserId(userId, Instant.now());
    }

    @Transactional(readOnly = true)
    public List<NotificationPreferenceItem> getPreferences(Long userId) {
        Map<String, NotificationPreference> byType = preferenceRepository.findByUserId(userId).stream()
                .collect(Collectors.toMap(NotificationPreference::getEventType, p -> p));
        return SUPPORTED_EVENT_TYPES.entrySet().stream()
                .map(entry -> {
                    NotificationPreference pref = byType.get(entry.getKey());
                    return new NotificationPreferenceItem(
                            entry.getKey(),
                            entry.getValue(),
                            pref == null || pref.isInAppEnabled(),
                            pref == null || pref.isEmailEnabled()
                    );
                })
                .toList();
    }

    @Transactional
    public List<NotificationPreferenceItem> updatePreferences(
            Long userId,
            UpdateNotificationPreferencesRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        for (PreferenceUpdateEntry entry : request.preferences()) {
            String key = entry.eventType().trim().toUpperCase();
            if (!SUPPORTED_EVENT_TYPES.containsKey(key)) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.VALIDATION_ERROR,
                        "Unsupported notification event type: " + key
                );
            }
            NotificationPreference pref = preferenceRepository.findByUserIdAndEventType(userId, key)
                    .orElseGet(() -> new NotificationPreference(user, key, entry.inAppEnabled(), entry.emailEnabled()));
            pref.setInAppEnabled(entry.inAppEnabled());
            pref.setEmailEnabled(entry.emailEnabled());
            preferenceRepository.save(pref);
        }

        return getPreferences(userId);
    }

    private NotificationResponse toResponse(Notification n) {
        return new NotificationResponse(
                n.getPublicId(),
                n.getEventType(),
                n.getTitle(),
                n.getMessage(),
                n.isRead(),
                n.getCreatedAt().toString()
        );
    }
}
