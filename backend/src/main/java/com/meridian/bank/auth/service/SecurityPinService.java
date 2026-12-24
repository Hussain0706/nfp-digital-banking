package com.meridian.bank.auth.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.ResetPinWithOtpRequest;
import com.meridian.bank.auth.dto.SessionItemResponse;
import com.meridian.bank.auth.dto.SetTransactionPinRequest;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.OtpPurpose;
import com.meridian.bank.auth.entity.RefreshToken;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.RefreshTokenRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class SecurityPinService {

    private static final Duration PIN_OTP_TTL = Duration.ofMinutes(5);
    private static final Set<String> TRIVIAL_PINS = Set.of(
            "0000", "1111", "2222", "3333", "4444", "5555", "6666", "7777", "8888", "9999",
            "1234", "4321", "000000", "111111", "123456", "654321"
    );

    private final CustomerProfileRepository profileRepository;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthSecurityHelper securityHelper;
    private final OtpService otpService;
    private final AuditService auditService;

    public SecurityPinService(
            CustomerProfileRepository profileRepository,
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            AuthSecurityHelper securityHelper,
            OtpService otpService,
            AuditService auditService) {
        this.profileRepository = profileRepository;
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityHelper = securityHelper;
        this.otpService = otpService;
        this.auditService = auditService;
    }

    @Transactional
    public MessageResponse setOrChangePin(Long userId, SetTransactionPinRequest request, String clientIp) {
        CustomerProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer profile not found."
                ));

        validatePinStrength(request.pin());

        if (profile.getPinHash() != null) {
            if (profile.isPinLocked()) {
                throw new BankException(
                        HttpStatus.LOCKED,
                        ErrorCode.PIN_LOCKED,
                        "Transaction PIN is locked. Reset it with an email OTP."
                );
            }
            if (request.currentPin() == null || !passwordEncoder.matches(request.currentPin(), profile.getPinHash())) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.PIN_INCORRECT,
                        "Current transaction PIN is incorrect."
                );
            }
        }

        boolean isInitialSet = (profile.getPinHash() == null);
        profile.setPinHash(passwordEncoder.encode(request.pin()));
        profile.setPinFailedAttempts(0);
        profile.setPinLocked(false);
        profileRepository.save(profile);

        auditService.record(
                userId,
                isInitialSet ? "TRANSACTION_PIN_SET" : "TRANSACTION_PIN_UPDATED",
                "CUSTOMER_PROFILE",
                profile.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                isInitialSet ? "Transaction PIN configured" : "Transaction PIN updated",
                null
        );

        return new MessageResponse("Transaction PIN saved.");
    }

    @Transactional
    public MessageResponse requestPinResetOtp(Long userId, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        CustomerProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer profile not found."
                ));

        otpService.issueOtp(user, profile.getFirstName(), OtpPurpose.PIN_RESET, PIN_OTP_TTL, true);

        auditService.record(
                userId,
                "TRANSACTION_PIN_OTP_REQUESTED",
                "CUSTOMER_PROFILE",
                profile.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "PIN reset verification code dispatched",
                null
        );

        return new MessageResponse("A 6-digit PIN reset code has been sent to your registered email.");
    }

    @Transactional
    public MessageResponse resetPinWithOtp(Long userId, ResetPinWithOtpRequest request, String clientIp) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        CustomerProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer profile not found."
                ));

        validatePinStrength(request.newPin());
        otpService.verifyAndConsume(user.getEmail().toLowerCase(Locale.ROOT), request.otp(), OtpPurpose.PIN_RESET);

        profile.setPinHash(passwordEncoder.encode(request.newPin()));
        profile.setPinFailedAttempts(0);
        profile.setPinLocked(false);
        profileRepository.save(profile);

        auditService.record(
                userId,
                "TRANSACTION_PIN_RESET",
                "CUSTOMER_PROFILE",
                profile.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Transaction PIN unlocked/reset with email OTP",
                null
        );

        return new MessageResponse("Transaction PIN has been reset and unlocked.");
    }

    @Transactional(readOnly = true)
    public List<SessionItemResponse> listActiveSessions(Long userId) {
        return refreshTokenRepository
                .findByUserIdAndRevokedFalseAndExpiresAtAfterOrderByCreatedAtDesc(userId, Instant.now())
                .stream()
                .map(rt -> new SessionItemResponse(
                        rt.getId(),
                        rt.getDeviceInfo() != null ? rt.getDeviceInfo() : "Browser session",
                        rt.getCreatedAt().toString(),
                        rt.getExpiresAt().toString(),
                        false
                ))
                .toList();
    }

    @Transactional
    public void revokeSession(Long userId, Long sessionId, String clientIp) {
        RefreshToken token = refreshTokenRepository.findByIdAndUserId(sessionId, userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Active session not found."
                ));
        refreshTokenRepository.revokeFamily(token.getFamilyId());
        auditService.record(
                userId,
                "SESSION_REVOKED",
                "REFRESH_TOKEN",
                String.valueOf(sessionId),
                clientIp,
                AuditOutcome.SUCCESS,
                "User revoked active refresh session",
                null
        );
    }

    // Shared PIN verification helper used for revealing full account numbers and authorizing transfers.
    @Transactional
    public void verifyPin(Long userId, String rawPin, String clientIp) {
        CustomerProfile profile = profileRepository.findByUserId(userId)
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Customer profile not found."
                ));

        if (profile.getPinHash() == null) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.PIN_NOT_SET,
                    "Set a transaction PIN in Profile & Security first."
            );
        }

        if (profile.isPinLocked()) {
            throw new BankException(
                    HttpStatus.LOCKED,
                    ErrorCode.PIN_LOCKED,
                    "Transaction PIN is locked after 3 wrong attempts. Reset your PIN using an OTP."
            );
        }

        if (!passwordEncoder.matches(rawPin, profile.getPinHash())) {
            boolean lockedNow = securityHelper.recordFailedPinAttempt(profile.getId());
            auditService.record(
                    userId,
                    lockedNow ? "TRANSACTION_PIN_LOCKED" : "TRANSACTION_PIN_FAILED",
                    "CUSTOMER_PROFILE",
                    profile.getPublicId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    lockedNow ? "PIN locked after 3 failed attempts" : "Incorrect PIN",
                    null
            );
            if (lockedNow) {
                throw new BankException(
                        HttpStatus.LOCKED,
                        ErrorCode.PIN_LOCKED,
                        "Transaction PIN is locked after 3 wrong attempts. Reset your PIN using an OTP."
                );
            }
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.PIN_INCORRECT,
                    "Transaction PIN is incorrect."
            );
        }

        if (profile.getPinFailedAttempts() > 0) {
            profile.setPinFailedAttempts(0);
            profileRepository.save(profile);
        }
    }

    private void validatePinStrength(String pin) {
        if (TRIVIAL_PINS.contains(pin)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Choose a less predictable transaction PIN."
            );
        }
    }
}
