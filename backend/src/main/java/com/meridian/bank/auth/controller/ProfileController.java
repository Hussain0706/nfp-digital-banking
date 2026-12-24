package com.meridian.bank.auth.controller;

import com.meridian.bank.auth.dto.ChangePasswordRequest;
import com.meridian.bank.auth.dto.MessageResponse;
import com.meridian.bank.auth.dto.ProfileResponse;
import com.meridian.bank.auth.dto.UpdateProfileRequest;
import com.meridian.bank.auth.service.ProfileService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/profile")
@Tag(name = "Profile", description = "Personal details, password updates, and recent security events")
public class ProfileController {

    private final ProfileService profileService;

    public ProfileController(ProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "View own profile, security status, and recent security events")
    public ResponseEntity<ProfileResponse> getProfile(@AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(profileService.getProfile(principal.getUserId()));
    }

    @PutMapping
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Update personal details")
    public ResponseEntity<ProfileResponse> updateProfile(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody UpdateProfileRequest request,
            HttpServletRequest httpRequest) {
        profileService.updateProfile(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.ok(profileService.getProfile(principal.getUserId()));
    }

    @PostMapping("/change-password")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Change password (validates current password and revokes active refresh sessions)")
    public ResponseEntity<MessageResponse> changePassword(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(profileService.changePassword(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
