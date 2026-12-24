package com.meridian.bank.goal.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.goal.dto.SavingsGoalDtos.ContributeGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.CreateGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.SavingsGoalResponse;
import com.meridian.bank.goal.service.SavingsGoalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/savings-goals")
@PreAuthorize("hasRole('CUSTOMER')")
@Tag(name = "Savings Goals", description = "Named savings pots with target tracking and ledger-backed contributions")
public class SavingsGoalController {

    private final SavingsGoalService savingsGoalService;

    public SavingsGoalController(SavingsGoalService savingsGoalService) {
        this.savingsGoalService = savingsGoalService;
    }

    @GetMapping
    @Operation(summary = "List savings goals owned by the customer")
    public ResponseEntity<List<SavingsGoalResponse>> listMine(@AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(savingsGoalService.listMine(principal.getUserId()));
    }

    @PostMapping
    @Operation(summary = "Create a new named savings goal")
    public ResponseEntity<SavingsGoalResponse> create(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody CreateGoalRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                savingsGoalService.create(principal.getUserId(), request, MaskingUtil.extractClientIp(httpRequest))
        );
    }

    @PostMapping("/{publicId}/contribute")
    @Operation(summary = "Contribute funds from linked savings account to goal (requires Idempotency-Key and PIN)")
    public ResponseEntity<SavingsGoalResponse> contribute(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody ContributeGoalRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(savingsGoalService.contribute(
                principal.getUserId(),
                publicId,
                idempotencyKey,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @DeleteMapping("/{publicId}")
    @Operation(summary = "Release accumulated funds back to linked savings account and cancel goal")
    public ResponseEntity<SavingsGoalResponse> cancelAndRelease(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(savingsGoalService.cancelAndRelease(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
