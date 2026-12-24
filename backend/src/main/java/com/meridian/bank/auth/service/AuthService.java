package com.meridian.bank.auth.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.dto.AuthTokenResponse;
import com.meridian.bank.auth.dto.ForgotPasswordRequest;
import com.meridian.bank.auth.dto.LoginRequest;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.RegisterRequest;
import com.meridian.bank.auth.dto.ResendOtpRequest;
import com.meridian.bank.auth.dto.ResetPasswordRequest;
import com.meridian.bank.auth.dto.VerifyOtpRequest;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.OtpPurpose;
import com.meridian.bank.auth.entity.RefreshToken;
import com.meridian.bank.auth.entity.Role;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.event.PasswordChangedEvent;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.RefreshTokenRepository;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.config.SecurityProperties;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.security.JwtService;
import com.meridian.bank.common.util.HashUtil;
import com.meridian.bank.common.util.MaskingUtil;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private static final Duration EMAIL_OTP_TTL = Duration.ofMinutes(5);
    private static final Duration PASSWORD_RESET_TTL = Duration.ofMinutes(15);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final CustomerProfileRepository profileRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final PasswordPolicyValidator passwordPolicyValidator;
    private final OtpService otpService;
    private final JwtService jwtService;
    private final AuthSecurityHelper securityHelper;
    private final AuditService auditService;
    private final SecurityProperties securityProperties;
    private final ApplicationEventPublisher eventPublisher;

    public AuthService(
            UserRepository userRepository,
            RoleRepository roleRepository,
            CustomerProfileRepository profileRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            PasswordPolicyValidator passwordPolicyValidator,
            OtpService otpService,
            JwtService jwtService,
            AuthSecurityHelper securityHelper,
            AuditService auditService,
            SecurityProperties securityProperties,
            ApplicationEventPublisher eventPublisher) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.profileRepository = profileRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.passwordPolicyValidator = passwordPolicyValidator;
        this.otpService = otpService;
        this.jwtService = jwtService;
        this.securityHelper = securityHelper;
        this.auditService = auditService;
        this.securityProperties = securityProperties;
        this.eventPublisher = eventPublisher;
    }

    public record LoginResult(AuthTokenResponse response, String rawRefreshToken) {
    }

    @Transactional
    public MessageResponse register(RegisterRequest request, String clientIp) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        passwordPolicyValidator.validate(request.password(), normalizedEmail);

        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new BankException(
                    HttpStatus.CONFLICT,
                    ErrorCode.EMAIL_ALREADY_REGISTERED,
                    "An account with this email already exists."
            );
        }

        Role customerRole = roleRepository.findByName(RoleName.CUSTOMER)
                .orElseThrow(() -> new IllegalStateException("CUSTOMER role not seeded"));

        User user = new User(normalizedEmail, passwordEncoder.encode(request.password()));
        user.addRole(customerRole);
        user = userRepository.save(user);

        CustomerProfile profile = new CustomerProfile(
                user,
                request.firstName().trim(),
                request.lastName().trim(),
                request.phone().trim()
        );
        profileRepository.save(profile);

        otpService.issueOtp(user, profile.getFirstName(), OtpPurpose.EMAIL_VERIFICATION, EMAIL_OTP_TTL, false);
        auditService.record(
                user.getId(),
                "REGISTER",
                "USER",
                user.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Customer registration initiated",
                null
        );

        return new MessageResponse("Registration successful. Enter the 6-digit verification code sent to your email.");
    }

    @Transactional
    public MessageResponse verifyOtp(VerifyOtpRequest request, String clientIp) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCaseAndDeletedFalse(normalizedEmail)
                .orElseThrow(() -> new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.OTP_INVALID,
                        "Verification code is invalid or has already been used."
                ));

        otpService.verifyAndConsume(normalizedEmail, request.otp(), OtpPurpose.EMAIL_VERIFICATION);
        if (user.getStatus() == UserStatus.PENDING_VERIFICATION) {
            user.setStatus(UserStatus.ACTIVE);
            userRepository.save(user);
        }

        auditService.record(
                user.getId(),
                "OTP_VERIFY",
                "USER",
                user.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Email verified",
                null
        );
        return new MessageResponse("Email verified. You may now sign in.");
    }

    @Transactional
    public MessageResponse resendOtp(ResendOtpRequest request, String clientIp) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        userRepository.findByEmailIgnoreCaseAndDeletedFalse(normalizedEmail).ifPresent(user -> {
            if (user.getStatus() == UserStatus.PENDING_VERIFICATION) {
                String firstName = profileRepository.findByUserId(user.getId())
                        .map(CustomerProfile::getFirstName)
                        .orElse("Customer");
                otpService.issueOtp(user, firstName, OtpPurpose.EMAIL_VERIFICATION, EMAIL_OTP_TTL, true);
                auditService.record(
                        user.getId(),
                        "OTP_RESEND",
                        "USER",
                        user.getPublicId(),
                        clientIp,
                        AuditOutcome.SUCCESS,
                        "Verification OTP resent",
                        null
                );
            }
        });

        return new MessageResponse("If your account is awaiting verification, a new code has been sent.");
    }

    @Transactional
    public LoginResult login(LoginRequest request, String deviceInfo, String clientIp) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailIgnoreCaseAndDeletedFalse(normalizedEmail).orElse(null);

        if (user == null) {
            auditService.record(
                    null,
                    "LOGIN_FAILURE",
                    "USER",
                    "unknown",
                    clientIp,
                    AuditOutcome.FAILURE,
                    "Invalid credentials",
                    null
            );
            throw invalidCredentials();
        }

        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
            auditService.record(
                    user.getId(),
                    "LOGIN_FAILURE",
                    "USER",
                    user.getPublicId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    "Account locked",
                    null
            );
            throw new BankException(
                    HttpStatus.LOCKED,
                    ErrorCode.ACCOUNT_LOCKED,
                    "Account is temporarily locked due to repeated failed sign-in attempts. Try again in 15 minutes."
            );
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            boolean lockedNow = securityHelper.recordFailedLoginAttempt(user.getId());
            auditService.record(
                    user.getId(),
                    lockedNow ? "ACCOUNT_LOCKED" : "LOGIN_FAILURE",
                    "USER",
                    user.getPublicId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    lockedNow ? "Account locked after 5 failed attempts" : "Invalid credentials",
                    null
            );
            if (lockedNow) {
                throw new BankException(
                        HttpStatus.LOCKED,
                        ErrorCode.ACCOUNT_LOCKED,
                        "Account is temporarily locked due to repeated failed sign-in attempts. Try again in 15 minutes."
                );
            }
            throw invalidCredentials();
        }

        if (user.getStatus() == UserStatus.PENDING_VERIFICATION) {
            throw new BankException(
                    HttpStatus.FORBIDDEN,
                    ErrorCode.EMAIL_NOT_VERIFIED,
                    "Verify your email address before signing in."
            );
        }

        if (user.getStatus() == UserStatus.DISABLED) {
            throw new BankException(
                    HttpStatus.FORBIDDEN,
                    ErrorCode.ACCOUNT_DISABLED,
                    "This user account is disabled. Contact support."
            );
        }

        Instant previousLogin = user.getLastLoginAt();
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        String familyId = UUID.randomUUID().toString();
        String rawRefreshToken = createAndStoreRefreshToken(user, familyId, deviceInfo);
        AuthTokenResponse tokenResponse = buildAuthResponse(user, previousLogin);

        auditService.record(
                user.getId(),
                "LOGIN_SUCCESS",
                "USER",
                user.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Signed in",
                null
        );
        return new LoginResult(tokenResponse, rawRefreshToken);
    }

    @Transactional
    public LoginResult refresh(String rawRefreshToken, String deviceInfo, String clientIp) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BankException(
                    HttpStatus.UNAUTHORIZED,
                    ErrorCode.REFRESH_TOKEN_INVALID,
                    "Refresh session is missing. Sign in again."
            );
        }

        String tokenHash = HashUtil.sha256Hex(rawRefreshToken);
        RefreshToken existing = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new BankException(
                        HttpStatus.UNAUTHORIZED,
                        ErrorCode.REFRESH_TOKEN_INVALID,
                        "Refresh session is invalid. Sign in again."
                ));

        User user = existing.getUser();
        if (existing.isRevoked()) {
            // Reuse of an already-rotated token indicates theft: revoke the entire token family.
            securityHelper.revokeTokenFamily(existing.getFamilyId());
            auditService.record(
                    user.getId(),
                    "TOKEN_REUSE_DETECTED",
                    "REFRESH_TOKEN",
                    existing.getFamilyId(),
                    clientIp,
                    AuditOutcome.FAILURE,
                    "Revoked refresh token reused; token family invalidated",
                    null
            );
            throw new BankException(
                    HttpStatus.UNAUTHORIZED,
                    ErrorCode.REFRESH_TOKEN_REUSE_DETECTED,
                    "Session invalidated for security reasons. Please sign in again."
            );
        }

        if (existing.getExpiresAt().isBefore(Instant.now()) || user.isDeleted() || user.getStatus() != UserStatus.ACTIVE) {
            existing.revoke();
            refreshTokenRepository.save(existing);
            throw new BankException(
                    HttpStatus.UNAUTHORIZED,
                    ErrorCode.REFRESH_TOKEN_INVALID,
                    "Session has expired. Sign in again."
            );
        }

        existing.revoke();
        refreshTokenRepository.save(existing);

        String rotatedRawToken = createAndStoreRefreshToken(user, existing.getFamilyId(), deviceInfo);
        AuthTokenResponse response = buildAuthResponse(user, user.getLastLoginAt());

        auditService.record(
                user.getId(),
                "TOKEN_REFRESH",
                "REFRESH_TOKEN",
                existing.getFamilyId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Refresh token rotated",
                null
        );
        return new LoginResult(response, rotatedRawToken);
    }

    @Transactional
    public void logout(String rawRefreshToken, Long currentUserId, String clientIp) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            String tokenHash = HashUtil.sha256Hex(rawRefreshToken);
            refreshTokenRepository.findByTokenHash(tokenHash).ifPresent(token -> {
                refreshTokenRepository.revokeFamily(token.getFamilyId());
            });
        }
        auditService.record(
                currentUserId,
                "LOGOUT",
                "USER",
                currentUserId != null ? String.valueOf(currentUserId) : "unknown",
                clientIp,
                AuditOutcome.SUCCESS,
                "Signed out",
                null
        );
    }

    @Transactional
    public MessageResponse forgotPassword(ForgotPasswordRequest request, String clientIp) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        userRepository.findByEmailIgnoreCaseAndDeletedFalse(normalizedEmail).ifPresent(user -> {
            if (user.getStatus() == UserStatus.ACTIVE) {
                String firstName = profileRepository.findByUserId(user.getId())
                        .map(CustomerProfile::getFirstName)
                        .orElse("Customer");
                otpService.issueOtp(user, firstName, OtpPurpose.PASSWORD_RESET, PASSWORD_RESET_TTL, false);
                auditService.record(
                        user.getId(),
                        "PASSWORD_RESET_REQUEST",
                        "USER",
                        user.getPublicId(),
                        clientIp,
                        AuditOutcome.SUCCESS,
                        "Password reset code issued",
                        null
                );
            }
        });

        // Identical response regardless of whether the email exists.
        return new MessageResponse("If an active account matches that email, a password reset code has been sent.");
    }

    @Transactional
    public MessageResponse resetPassword(ResetPasswordRequest request, String clientIp) {
        String normalizedEmail = request.email().trim().toLowerCase(Locale.ROOT);
        passwordPolicyValidator.validate(request.newPassword(), normalizedEmail);

        User user = userRepository.findByEmailIgnoreCaseAndDeletedFalse(normalizedEmail)
                .orElseThrow(() -> new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.OTP_INVALID,
                        "Reset code is invalid or has already been used."
                ));

        otpService.verifyAndConsume(normalizedEmail, request.otp(), OtpPurpose.PASSWORD_RESET);

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        userRepository.save(user);

        refreshTokenRepository.revokeAllForUser(user.getId());

        auditService.record(
                user.getId(),
                "PASSWORD_RESET_COMPLETE",
                "USER",
                user.getPublicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Password reset and active sessions revoked",
                null
        );

        String firstName = profileRepository.findByUserId(user.getId())
                .map(CustomerProfile::getFirstName)
                .orElse("Customer");
        eventPublisher.publishEvent(new PasswordChangedEvent(
                user.getId(),
                user.getEmail(),
                firstName,
                "Password reset"
        ));

        return new MessageResponse("Password updated. Sign in with your new password.");
    }

    @Transactional(readOnly = true)
    public AuthTokenResponse.UserSummaryResponse getCurrentUserSummary(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BankException(HttpStatus.NOT_FOUND, ErrorCode.RESOURCE_NOT_FOUND, "User not found."));
        return toUserSummary(user, user.getLastLoginAt());
    }

    private String createAndStoreRefreshToken(User user, String familyId, String deviceInfo) {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        String tokenHash = HashUtil.sha256Hex(rawToken);
        Instant expiresAt = Instant.now().plusSeconds(securityProperties.refreshTtlSeconds());
        RefreshToken entity = new RefreshToken(user, tokenHash, familyId, deviceInfo, expiresAt);
        refreshTokenRepository.save(entity);
        return rawToken;
    }

    private AuthTokenResponse buildAuthResponse(User user, Instant displayedLastLogin) {
        String accessToken = jwtService.generateAccessToken(user);
        return new AuthTokenResponse(
                accessToken,
                "Bearer",
                jwtService.getAccessTtlSeconds(),
                toUserSummary(user, displayedLastLogin)
        );
    }

    private AuthTokenResponse.UserSummaryResponse toUserSummary(User user, Instant lastLogin) {
        CustomerProfile profile = profileRepository.findByUserId(user.getId()).orElse(null);
        String firstName = profile != null ? profile.getFirstName() : "NFP";
        String lastName = profile != null ? profile.getLastName() : "User";
        List<String> roles = user.getRoles().stream()
                .map(r -> r.getName().name())
                .sorted()
                .toList();

        return new AuthTokenResponse.UserSummaryResponse(
                user.getPublicId(),
                MaskingUtil.maskEmail(user.getEmail()),
                firstName,
                lastName,
                roles,
                lastLogin != null ? lastLogin.toString() : null
        );
    }

    private BankException invalidCredentials() {
        return new BankException(
                HttpStatus.UNAUTHORIZED,
                ErrorCode.INVALID_CREDENTIALS,
                "Invalid email or password."
        );
    }
}
