package com.meridian.bank.transaction.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.service.DemoCashDeskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/transactions")
@Tag(name = "Demo Cash Desk", description = "Simulated deposits and withdrawals balanced against CASH_SETTLEMENT")
public class CashDeskController {

    private final DemoCashDeskService cashDeskService;

    public CashDeskController(DemoCashDeskService cashDeskService) {
        this.cashDeskService = cashDeskService;
    }

    @PostMapping("/deposit")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Demo cash desk simulated deposit (requires Idempotency-Key)")
    public ResponseEntity<TransactionSummaryResponse> deposit(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CashDeskRequest request,
            HttpServletRequest httpRequest) {
        TransactionSummaryResponse response = cashDeskService.deposit(
                principal.getUserId(),
                idempotencyKey,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @PostMapping("/withdraw")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Demo cash desk simulated withdrawal (requires Idempotency-Key)")
    public ResponseEntity<TransactionSummaryResponse> withdraw(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CashDeskRequest request,
            HttpServletRequest httpRequest) {
        TransactionSummaryResponse response = cashDeskService.withdraw(
                principal.getUserId(),
                idempotencyKey,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
