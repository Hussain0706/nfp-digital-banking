package com.meridian.bank.employee.controller;

import com.meridian.bank.account.dto.KycDecisionRequest;
import com.meridian.bank.account.dto.KycDocumentResponse;
import com.meridian.bank.account.service.KycService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/employee/kyc")
@Tag(name = "Employee KYC", description = "Employee KYC queue inspection and approval decisions")
public class EmployeeKycController {

    private final KycService kycService;

    public EmployeeKycController(KycService kycService) {
        this.kycService = kycService;
    }

    @GetMapping("/pending")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "List pending KYC submissions (viewable by EMPLOYEE and ADMIN)")
    public ResponseEntity<Page<KycDocumentResponse>> pendingQueue(
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(kycService.getPendingQueue(pageable));
    }

    @GetMapping("/{publicId}/file")
    @PreAuthorize("hasAnyRole('EMPLOYEE', 'ADMIN')")
    @Operation(summary = "Stream uploaded KYC document for review")
    public ResponseEntity<Resource> viewFile(@PathVariable String publicId) {
        KycService.DocumentFilePayload payload = kycService.loadDocumentFile(publicId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + payload.originalFilename() + "\"")
                .body(payload.resource());
    }

    @PatchMapping("/{publicId}/decision")
    @PreAuthorize("hasRole('EMPLOYEE')")
    @Operation(summary = "Approve or reject a KYC submission with a mandatory reason")
    public ResponseEntity<KycDocumentResponse> decide(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody KycDecisionRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(kycService.decide(
                publicId,
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
