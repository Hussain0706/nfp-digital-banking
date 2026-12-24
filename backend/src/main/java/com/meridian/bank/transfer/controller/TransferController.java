package com.meridian.bank.transfer.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.transfer.dto.CreateTransferRequest;
import com.meridian.bank.transfer.dto.TransferLimitsResponse;
import com.meridian.bank.transfer.dto.TransferResponse;
import com.meridian.bank.transfer.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transfers")
@Tag(name = "Transfers", description = "Customer internal funds transfer, limits, and transfer history")
public class TransferController {

    private final TransferService transferService;

    public TransferController(TransferService transferService) {
        this.transferService = transferService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Execute an internal funds transfer (requires Idempotency-Key and transaction PIN)")
    public ResponseEntity<TransferResponse> transfer(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request,
            HttpServletRequest httpRequest) {
        TransferResponse response = transferService.transfer(
                principal.getUserId(),
                idempotencyKey,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/limits")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Fetch effective transfer limits and remaining daily/monthly allowance")
    public ResponseEntity<TransferLimitsResponse> getLimits(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(transferService.getLimits(principal.getUserId()));
    }

    @GetMapping("/history")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List paginated internal transfer history for current customer")
    public ResponseEntity<Page<TransferResponse>> history(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        int clampedSize = Math.min(Math.max(size, 1), 50);
        return ResponseEntity.ok(transferService.getHistory(principal.getUserId(), PageRequest.of(Math.max(page, 0), clampedSize)));
    }
}
