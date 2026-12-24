package com.meridian.bank.auth.service;

import com.meridian.bank.auth.entity.OtpPurpose;
import com.meridian.bank.auth.entity.OtpVerification;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.event.OtpEmailRequestedEvent;
import com.meridian.bank.auth.repository.OtpVerificationRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
public class OtpService {

    public static final int MAX_ATTEMPTS = 3;
    public static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final OtpVerificationRepository otpRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthSecurityHelper securityHelper;
    private final ApplicationEventPublisher eventPublisher;

    public OtpService(
            OtpVerificationRepository otpRepository,
            PasswordEncoder passwordEncoder,
            AuthSecurityHelper securityHelper,
            ApplicationEventPublisher eventPublisher) {
        this.otpRepository = otpRepository;
        this.passwordEncoder = passwordEncoder;
        this.securityHelper = securityHelper;
        this.eventPublisher = eventPublisher;
    }

    @Transactional
    public void issueOtp(User user, String firstName, OtpPurpose purpose, Duration ttl, boolean enforceCooldown) {
        if (enforceCooldown) {
            Optional<OtpVerification> latest = otpRepository
                    .findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc(user.getEmail(), purpose);
            if (latest.isPresent() && latest.get().getCreatedAt().plus(RESEND_COOLDOWN).isAfter(Instant.now())) {
                throw new BankException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        ErrorCode.OTP_COOLDOWN_ACTIVE,
                        "Please wait 60 seconds before requesting another verification code."
                );
            }
        }

        // Invalidate any prior unused OTP for this email and purpose so only the newest code is active.
        otpRepository.findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc(user.getEmail(), purpose)
                .ifPresent(existing -> {
                    existing.markUsed();
                    otpRepository.save(existing);
                });

        String rawCode = String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
        String hashedCode = passwordEncoder.encode(rawCode);
        OtpVerification otp = new OtpVerification(
                user,
                user.getEmail(),
                hashedCode,
                purpose,
                Instant.now().plus(ttl)
        );
        otpRepository.save(otp);

        eventPublisher.publishEvent(new OtpEmailRequestedEvent(
                user.getEmail(),
                firstName,
                rawCode,
                purpose,
                ttl.toMinutes()
        ));
    }

    @Transactional
    public OtpVerification verifyAndConsume(String email, String rawCode, OtpPurpose purpose) {
        OtpVerification otp = otpRepository
                .findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc(email, purpose)
                .orElseThrow(() -> new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.OTP_INVALID,
                        "Verification code is invalid or has already been used."
                ));

        if (otp.getExpiresAt().isBefore(Instant.now())) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.OTP_EXPIRED,
                    "Verification code has expired. Request a new code."
            );
        }

        if (otp.getAttempts() >= MAX_ATTEMPTS) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.OTP_ATTEMPTS_EXCEEDED,
                    "Maximum verification attempts reached. Request a new code."
            );
        }

        if (!passwordEncoder.matches(rawCode, otp.getOtpHash())) {
            int attempts = securityHelper.recordFailedOtpAttempt(otp.getId());
            if (attempts >= MAX_ATTEMPTS) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.OTP_ATTEMPTS_EXCEEDED,
                        "Maximum verification attempts reached. Request a new code."
                );
            }
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.OTP_INVALID,
                    "Verification code is incorrect."
            );
        }

        otp.markUsed();
        return otpRepository.save(otp);
    }
}
