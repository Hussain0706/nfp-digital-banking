package com.meridian.bank.auth.service;

import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.OtpVerification;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.OtpVerificationRepository;
import com.meridian.bank.auth.repository.RefreshTokenRepository;
import com.meridian.bank.auth.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

@Service
public class AuthSecurityHelper {

    public static final int MAX_FAILED_LOGINS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);

    private final UserRepository userRepository;
    private final CustomerProfileRepository profileRepository;
    private final OtpVerificationRepository otpRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    public AuthSecurityHelper(
            UserRepository userRepository,
            CustomerProfileRepository profileRepository,
            OtpVerificationRepository otpRepository,
            RefreshTokenRepository refreshTokenRepository) {
        this.userRepository = userRepository;
        this.profileRepository = profileRepository;
        this.otpRepository = otpRepository;
        this.refreshTokenRepository = refreshTokenRepository;
    }

    // Commits failed login counter & lockout timestamp independently of the 401 exception thrown to caller.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordFailedLoginAttempt(Long userId) {
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            return false;
        }
        int nextAttempts = user.getFailedLoginAttempts() + 1;
        user.setFailedLoginAttempts(nextAttempts);
        boolean lockedNow = false;
        if (nextAttempts >= MAX_FAILED_LOGINS) {
            user.setLockedUntil(Instant.now().plus(LOCK_DURATION));
            lockedNow = true;
        }
        userRepository.save(user);
        return lockedNow;
    }

    // Commits OTP failure attempt counter independently of the 400 exception thrown to caller.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int recordFailedOtpAttempt(Long otpId) {
        OtpVerification otp = otpRepository.findById(otpId).orElse(null);
        if (otp == null) {
            return 0;
        }
        otp.incrementAttempts();
        otpRepository.save(otp);
        return otp.getAttempts();
    }

    // Revokes an entire refresh token family on reuse detection even when returning 401.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void revokeTokenFamily(String familyId) {
        refreshTokenRepository.revokeFamily(familyId);
    }

    // Commits failed transaction PIN counter and locks PIN after 3 wrong attempts.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordFailedPinAttempt(Long profileId) {
        CustomerProfile profile = profileRepository.findById(profileId).orElse(null);
        if (profile == null) {
            return false;
        }
        int next = profile.getPinFailedAttempts() + 1;
        profile.setPinFailedAttempts(next);
        boolean lockedNow = false;
        if (next >= 3) {
            profile.setPinLocked(true);
            lockedNow = true;
        }
        profileRepository.save(profile);
        return lockedNow;
    }
}
