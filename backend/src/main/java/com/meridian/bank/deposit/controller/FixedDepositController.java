package com.meridian.bank.deposit.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.deposit.dto.FixedDepositDtos.FixedDepositResponse;
import com.meridian.bank.deposit.dto.FixedDepositDtos.OpenFixedDepositRequest;
import com.meridian.bank.deposit.service.FixedDepositService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/deposits/fixed")
@PreAuthorize("hasRole('CUSTOMER')")
@Tag(name = "Fixed Deposits", description = "Book fixed deposits, track interest accrual, and settle prematurely or on maturity")
public class FixedDepositController {

    private final FixedDepositService fixedDepositService;

    public FixedDepositController(FixedDepositService fixedDepositService) {
        this.fixedDepositService = fixedDepositService;
    }

    @PostMapping
    @Operation(summary = "Book a new Fixed Deposit (requires Idempotency-Key and transaction PIN)")
    public ResponseEntity<FixedDepositResponse> open(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody OpenFixedDepositRequest request,
            HttpServletRequest httpRequest) {
        FixedDepositResponse created = fixedDepositService.openDeposit(
                principal.getUserId(),
                idempotencyKey,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List customer Fixed Deposits")
    public ResponseEntity<Page<FixedDepositResponse>> listMine(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(fixedDepositService.listMine(principal.getUserId(), page, size));
    }

    @PostMapping("/{publicId}/close")
    @Operation(summary = "Close or withdraw Fixed Deposit prematurely or on maturity")
    public ResponseEntity<FixedDepositResponse> close(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(fixedDepositService.closeDeposit(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
