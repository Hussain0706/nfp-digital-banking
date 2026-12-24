package com.meridian.bank.admin.controller;

import com.meridian.bank.account.dto.UnfreezeDecisionRequest;
import com.meridian.bank.account.dto.UnfreezeRequestResponse;
import com.meridian.bank.account.entity.UnfreezeRequestStatus;
import com.meridian.bank.account.service.EmployeeAccountService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/unfreeze-requests")
@Tag(name = "Admin Unfreeze Approvals", description = "Maker-checker administrator review of account unfreeze requests")
public class AdminUnfreezeController {

    private final EmployeeAccountService employeeAccountService;

    public AdminUnfreezeController(EmployeeAccountService employeeAccountService) {
        this.employeeAccountService = employeeAccountService;
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List account unfreeze requests for admin approval")
    public ResponseEntity<Page<UnfreezeRequestResponse>> list(
            @RequestParam(required = false) UnfreezeRequestStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(employeeAccountService.listUnfreezeRequests(status, page, size));
    }

    @PatchMapping("/{publicId}/decision")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "Approve or reject an account unfreeze request (maker-checker enforced)")
    public ResponseEntity<UnfreezeRequestResponse> decide(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody UnfreezeDecisionRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(employeeAccountService.decideUnfreeze(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
