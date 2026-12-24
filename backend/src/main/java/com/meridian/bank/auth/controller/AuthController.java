package com.meridian.bank.auth.controller;

import com.meridian.bank.auth.dto.AuthTokenResponse;
import com.meridian.bank.auth.dto.ForgotPasswordRequest;
import com.meridian.bank.auth.dto.LoginRequest;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.RegisterRequest;
import com.meridian.bank.auth.dto.ResendOtpRequest;
import com.meridian.bank.auth.dto.ResetPasswordRequest;
import com.meridian.bank.auth.dto.VerifyOtpRequest;
import com.meridian.bank.auth.service.AuthService;
import com.meridian.bank.common.config.SecurityProperties;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication", description = "Registration, email OTP, JWT login, refresh token rotation, and password reset")
public class AuthController {

    public static final String REFRESH_COOKIE_NAME = "meridian_refresh_token";
    private static final String REFRESH_COOKIE_PATH = "/api/v1/auth";

    private final AuthService authService;
    private final SecurityProperties securityProperties;

    public AuthController(AuthService authService, SecurityProperties securityProperties) {
        this.authService = authService;
        this.securityProperties = securityProperties;
    }

    @PostMapping("/register")
    @Operation(summary = "Register a new customer and send email OTP")
    public ResponseEntity<MessageResponse> register(
            @Valid @RequestBody RegisterRequest request,
            HttpServletRequest httpRequest) {
        MessageResponse response = authService.register(request, MaskingUtil.extractClientIp(httpRequest));
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/verify-otp")
    @Operation(summary = "Verify customer email using 6-digit OTP")
    public ResponseEntity<MessageResponse> verifyOtp(
            @Valid @RequestBody VerifyOtpRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.verifyOtp(request, MaskingUtil.extractClientIp(httpRequest)));
    }

    @PostMapping("/resend-otp")
    @Operation(summary = "Resend email verification OTP after 60-second cooldown")
    public ResponseEntity<MessageResponse> resendOtp(
            @Valid @RequestBody ResendOtpRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.resendOtp(request, MaskingUtil.extractClientIp(httpRequest)));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate and receive short-lived JWT plus HttpOnly refresh cookie")
    public ResponseEntity<AuthTokenResponse> login(
            @Valid @RequestBody LoginRequest request,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        AuthService.LoginResult result = authService.login(
                request,
                truncateDevice(userAgent),
                MaskingUtil.extractClientIp(httpRequest)
        );
        attachRefreshCookie(httpResponse, result.rawRefreshToken(), securityProperties.refreshTtlSeconds());
        return ResponseEntity.ok(result.response());
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate refresh cookie and issue a new JWT access token")
    public ResponseEntity<AuthTokenResponse> refresh(
            @RequestHeader(value = "X-Requested-With", required = false) String requestedWith,
            @RequestHeader(value = HttpHeaders.USER_AGENT, required = false) String userAgent,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        if (requestedWith == null || requestedWith.isBlank()) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.MISSING_SECURITY_HEADER,
                    "X-Requested-With header is required for token refresh."
            );
        }

        String rawRefreshToken = extractRefreshCookie(httpRequest);
        try {
            AuthService.LoginResult result = authService.refresh(
                    rawRefreshToken,
                    truncateDevice(userAgent),
                    MaskingUtil.extractClientIp(httpRequest)
            );
            attachRefreshCookie(httpResponse, result.rawRefreshToken(), securityProperties.refreshTtlSeconds());
            return ResponseEntity.ok(result.response());
        } catch (BankException ex) {
            if (ex.getStatus() == HttpStatus.UNAUTHORIZED) {
                clearRefreshCookie(httpResponse);
            }
            throw ex;
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke refresh token family and clear refresh cookie")
    public ResponseEntity<MessageResponse> logout(
            @AuthenticationPrincipal BankUserPrincipal principal,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse) {
        String rawRefreshToken = extractRefreshCookie(httpRequest);
        Long userId = principal != null ? principal.getUserId() : null;
        authService.logout(rawRefreshToken, userId, MaskingUtil.extractClientIp(httpRequest));
        clearRefreshCookie(httpResponse);
        return ResponseEntity.ok(new MessageResponse("Signed out successfully."));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a single-use password reset code")
    public ResponseEntity<MessageResponse> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.accepted().body(
                authService.forgotPassword(request, MaskingUtil.extractClientIp(httpRequest))
        );
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset password using code and revoke all active sessions")
    public ResponseEntity<MessageResponse> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.resetPassword(request, MaskingUtil.extractClientIp(httpRequest)));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current authenticated user summary")
    public ResponseEntity<AuthTokenResponse.UserSummaryResponse> me(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(authService.getCurrentUserSummary(principal.getUserId()));
    }

    private void attachRefreshCookie(HttpServletResponse response, String rawToken, long maxAgeSeconds) {
        ResponseCookie cookie = ResponseCookie.from(REFRESH_COOKIE_NAME, rawToken)
                .httpOnly(true)
                .secure(securityProperties.cookieSecure())
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(Duration.ofSeconds(maxAgeSeconds))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        attachRefreshCookie(response, "", 0);
    }

    private String extractRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        return Arrays.stream(cookies)
                .filter(c -> REFRESH_COOKIE_NAME.equals(c.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

    private String truncateDevice(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return "unknown";
        }
        return userAgent.length() > 250 ? userAgent.substring(0, 250) : userAgent;
    }
}
