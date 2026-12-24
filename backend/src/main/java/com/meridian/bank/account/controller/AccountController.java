package com.meridian.bank.account.controller;

import com.meridian.bank.account.dto.AccountBalanceResponse;
import com.meridian.bank.account.dto.AccountResponse;
import com.meridian.bank.account.dto.RevealAccountRequest;
import com.meridian.bank.account.dto.RevealAccountResponse;
import com.meridian.bank.account.service.AccountService;
import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/accounts")
@Tag(name = "Accounts", description = "Customer savings account opening, balance, and PIN-gated unmasking")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Request a new savings account")
    public ResponseEntity<AccountResponse> openAccount(
            @AuthenticationPrincipal BankUserPrincipal principal,
            HttpServletRequest httpRequest) {
        AccountResponse response = accountService.openSavingsAccount(
                principal.getUserId(),
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "List own accounts with masked numbers")
    public ResponseEntity<List<AccountResponse>> listOwnAccounts(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(accountService.getMyAccounts(principal.getUserId()));
    }

    @GetMapping("/balance")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get balances of own accounts")
    public ResponseEntity<List<AccountBalanceResponse>> getBalances(
            @AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(accountService.getMyBalances(principal.getUserId()));
    }

    @GetMapping("/{publicId}")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Get details and status history of one own account")
    public ResponseEntity<AccountResponse> getAccount(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId) {
        return ResponseEntity.ok(accountService.getMyAccountDetails(principal.getUserId(), publicId));
    }

    @PostMapping("/{publicId}/reveal")
    @PreAuthorize("hasRole('CUSTOMER')")
    @Operation(summary = "Verify transaction PIN and unmask full 12-digit account number (audited)")
    public ResponseEntity<RevealAccountResponse> revealAccountNumber(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody RevealAccountRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(accountService.revealAccountNumber(
                principal.getUserId(),
                publicId,
                request.pin(),
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
