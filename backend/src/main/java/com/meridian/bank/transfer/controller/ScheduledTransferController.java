package com.meridian.bank.transfer.controller;

import com.meridian.bank.common.security.BankUserPrincipal;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.CreateScheduledTransferRequest;
import com.meridian.bank.transfer.dto.ScheduledTransferDtos.ScheduledTransferResponse;
import com.meridian.bank.transfer.service.ScheduledTransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/scheduled-transfers")
@PreAuthorize("hasRole('CUSTOMER')")
@Tag(name = "Scheduled Transfers", description = "Customer standing instructions and scheduled transfers")
public class ScheduledTransferController {

    private final ScheduledTransferService scheduledTransferService;

    public ScheduledTransferController(ScheduledTransferService scheduledTransferService) {
        this.scheduledTransferService = scheduledTransferService;
    }

    @PostMapping
    @Operation(summary = "Create a ONE_TIME, WEEKLY, or MONTHLY scheduled transfer (requires transaction PIN)")
    public ResponseEntity<ScheduledTransferResponse> create(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @Valid @RequestBody CreateScheduledTransferRequest request,
            HttpServletRequest httpRequest) {
        ScheduledTransferResponse created = scheduledTransferService.create(
                principal.getUserId(),
                request,
                MaskingUtil.extractClientIp(httpRequest)
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping
    @Operation(summary = "List customer standing instructions")
    public ResponseEntity<Page<ScheduledTransferResponse>> listMine(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(scheduledTransferService.listMine(principal.getUserId(), page, size));
    }

    @PatchMapping("/{publicId}/pause")
    @Operation(summary = "Pause an ACTIVE scheduled transfer")
    public ResponseEntity<ScheduledTransferResponse> pause(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(scheduledTransferService.pause(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @PatchMapping("/{publicId}/resume")
    @Operation(summary = "Resume a PAUSED scheduled transfer")
    public ResponseEntity<ScheduledTransferResponse> resume(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(scheduledTransferService.resume(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }

    @DeleteMapping("/{publicId}")
    @Operation(summary = "Cancel a scheduled transfer")
    public ResponseEntity<ScheduledTransferResponse> cancel(
            @AuthenticationPrincipal BankUserPrincipal principal,
            @PathVariable String publicId,
            HttpServletRequest httpRequest) {
        return ResponseEntity.ok(scheduledTransferService.cancel(
                principal.getUserId(),
                publicId,
                MaskingUtil.extractClientIp(httpRequest)
        ));
    }
}
