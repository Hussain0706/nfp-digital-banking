package com.meridian.bank.card.controller;

import com.meridian.bank.card.dto.CardDtos.CardResponse;
import com.meridian.bank.card.dto.CardDtos.IssueCardRequest;
import com.meridian.bank.card.dto.CardDtos.UpdateCardControlsRequest;
import com.meridian.bank.card.service.CardService;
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
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cards")
@PreAuthorize("hasRole('CUSTOMER')")
@Tag(name = "Virtual Debit Cards", description = "Simulated virtual debit cards and spend controls (masked card numbers only)")
public class CardController {

    private final CardService cardService;

    public CardController(CardService cardService) {
        this.cardService = cardService;
    }

    @GetMapping
    @Operation(summary = "List virtual debit cards owned by the customer")
    public ResponseEntity<List<CardResponse>> listMine(@AuthenticationPrincipal BankUserPrincipal principal) {
        return ResponseEntity.ok(cardService.listMine(principal.getUserId()));
    }

    @PostMapping
    @Operation(summary = "Issue a new virtual debit card for an ACTIVE savings account")
    public ResponseEntity<CardResponse> issue(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody IssueCardRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                cardService.issueCard(principal.getUserId(), request, MaskingUtil.extractClientIp(httpRequest))
        );
    }

    @PatchMapping("/{publicId}/controls")
    @Operation(summary = "Freeze/unfreeze/block card, adjust daily limit, and toggle payment channels")
    public ResponseEntity<CardResponse> updateControls(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            @Valid @RequestBody UpdateCardControlsRequest request,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(cardService.updateControls(
                principal.getUserId(),
                publicId,
                request,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
