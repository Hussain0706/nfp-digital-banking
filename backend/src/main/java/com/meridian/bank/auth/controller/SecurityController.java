package com.meridian.bank.auth.controller;

import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.ResetPinWithOtpRequest;
import com.meridian.bank.auth.dto.SessionItemResponse;
import com.meridian.bank.auth.dto.SetTransactionPinRequest;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/security")
@Tag(name = "Security", description = "Customer transaction PIN, OTP reset, and active sessions")
public class SecurityController {

    private final SecurityPinService securityPinService;

    public SecurityController(SecurityPinService securityPinService) {
        this.securityPinService = securityPinService;
    }

    @PostMapping("/pin")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Set or update customer transaction PIN")
    public ResponseEntity<MessageResponse> setPin(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody SetTransactionPinRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(securityPinService.setOrChangePin(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @PostMapping("/pin/reset-otp")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Request email OTP to unlock or reset transaction PIN")
    public ResponseEntity<MessageResponse> requestPinResetOtp(
            @AuthenticationPrincipal BankUserPrincipal principal,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(securityPinService.requestPinResetOtp(
                principal.getUserId(),
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @PostMapping("/pin/reset")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Verify OTP and set a new transaction PIN")
    public ResponseEntity<MessageResponse> resetPin(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody ResetPinWithOtpRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(securityPinService.resetPinWithOtp(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @GetMapping("/sessions")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "List active refresh sessions for current user")
    public ResponseEntity<List<SessionItemResponse>> listSessions(@AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(securityPinService.listActiveSessions(principal.getUserId()));
    }

    @DeleteMapping("/sessions/{sessionId}")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Revoke an active refresh session")
    public ResponseEntity<Void> revokeSession(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable Long sessionId,
            HttpServletRequest httpRequest) {
        securityPinService.revokeSession(
                principal.getUserId(),
                sessionId,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.noContent().build();
    }
}
