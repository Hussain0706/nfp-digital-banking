package com.meridian.bank.auth.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.repository.AuditLogRepository;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.dto.ChangePasswordRequest;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.ProfileResponse;
import com.meridian.bank.auth.dto.UpdateProfileRequest;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.KycStatus;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.event.PasswordChangedEvent;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.RefreshTokenRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ProfileService {

    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final AuditLogRepository auditLogRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final AuditService auditService;
    private final ApplicationEventPublisher eventPublisher;

    public ProfileService(
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            AuditLogRepository auditLogRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            PasswordPolicyValidator passwordPolicyValidator,
            AuditService auditService,
            ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.auditLogRepository = auditLogRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicyValidator = passwordPolicyValidator;
        this.auditService = auditService;
        this.eventPublisher = eventPublisher;
    }

    @Transactional(readOnly = true)
    public ProfileResponse getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        CustomerProfile profile = profileRepository.findByUserId(userId).orElse(null);
        return toResponse(user, profile);
    }

    @Transactional
    public ProfileResponse updateProfile(Long userId, UpdateProfileRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        String normalizedPhone = normalizePhone(request.phone());
        CustomerProfile profile = profileRepository.findByUserId(userId).orElse(null);
        if (profile == null) {
            profile = new CustomerProfile(user, request.firstName().trim(), request.lastName().trim(), normalizedPhone);
        } else {
            profile.setFirstName(request.firstName().trim());
            profile.setLastName(request.lastName().trim());
            profile.setPhone(normalizedPhone);
        }
        profile.setDateOfBirth(request.dateOfBirth());
        profile.setAddressLine(trimToNull(request.addressLine()));
        profile.setCity(trimToNull(request.city()));
        profile.setState(trimToNull(request.state()));
        profile.setPostalCode(trimToNull(request.postalCode()));
        profile = profileRepository.save(profile);

        auditService.record(
                userId,
                "PROFILE_UPDATED",
                "CUSTOMER_PROFILE",
                profile.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Personal details updated",
                null
        );
        return toResponse(user, profile);
    }

    @Transactional
    public MessageResponse changePassword(Long userId, ChangePasswordRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            auditService.record(
                    userId,
                    "PASSWORD_CHANGE_FAILED",
                    "USER",
                    user.getPublicId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    "Current password mismatch",
                    null
            );
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_CREDENTIALS,
                    "Current password is incorrect."
            );
        }

        passwordPolicyValidator.validate(request.newPassword(), user.getEmail());
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.PASSWORD_POLICY_VIOLATION,
                    "New password must differ from your current password."
            );
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(userId);

        String firstName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");

        auditService.record(
                userId,
                "PASSWORD_CHANGED",
                "USER",
                user.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Password changed and active refresh sessions revoked",
                null
        );

        eventPublisher.publishEvent(new PasswordChangedEvent(
                userId,
                user.getEmail(),
                firstName,
                "Password changed"
        ));

        return new MessageResponse("Password updated successfully. Other sessions have been signed out.");
    }

    private ProfileResponse toResponse(User user, CustomerProfile profile) {
        List<String> roles = user.getRoles().stream()
                .map(r -> r.getName().name())
                .sorted()
                .toList();

        List<ProfileResponse.SecurityEventItem> events = auditLogRepository
                .findByActorIdOrderByCreatedAtDesc(user.getId(), PageRequest.of(0, 10))
                .stream()
                .map(a -> new ProfileResponse.SecurityEventItem(
                        a.getAction(),
                        a.getOutcome(),
                        a.getIpAddress(),
                        a.getReason(),
                        a.getCreatedAt().toString()
                ))
                .toList();

        String rawPhone = profile != null ? profile.getPhone() : "";
        return new ProfileResponse(
                user.getPublicId(),
                MaskingUtil.maskEmail(user.getEmail()),
                profile != null ? profile.getFirstName() : "NFP",
                profile != null ? profile.getLastName() : "Staff",
                rawPhone,
                MaskingUtil.maskPhone(rawPhone),
                profile != null && profile.getDateOfBirth() != null ? profile.getDateOfBirth().toString() : null,
                profile != null ? profile.getAddressLine() : null,
                profile != null ? profile.getCity() : null,
                profile != null ? profile.getState() : null,
                profile != null ? profile.getPostalCode() : null,
                profile != null ? profile.getKycStatus() : KycStatus.NOT_SUBMITTED,
                profile != null && profile.getPinHash() != null,
                profile != null && profile.isPinLocked(),
                profile != null && profile.getPinUpdatedAt() != null ? profile.getPinUpdatedAt().toString() : null,
                user.getLastLoginAt() != null ? user.getLastLoginAt().toString() : null,
                roles,
                events
        );
    }

    private String normalizePhone(String phone) {
        String digits = phone.trim();
        return digits.startsWith("+91") ? digits : "+91" + digits;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
