package com.meridian.bank.deposit.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.deposit.dto.FixedDepositDtos.FixedDepositResponse;
import com.meridian.bank.deposit.dto.FixedDepositDtos.OpenFixedDepositRequest;
import com.meridian.bank.deposit.entity.FixedDeposit;
import com.meridian.bank.deposit.entity.FixedDepositStatus;
import com.meridian.bank.deposit.repository.FixedDepositRepository;
import com.meridian.bank.transfer.service.IdempotencyService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@Service
public class FixedDepositService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final FixedDepositTxHelper txHelper;
    private final FixedDepositRepository fixedDepositRepository;
    private final IdempotencyService idempotencyService;
    private final SecurityPinService securityPinService;
    private final AuditService auditService;

    public FixedDepositService(
            FixedDepositTxHelper txHelper,
            FixedDepositRepository fixedDepositRepository,
            IdempotencyService idempotencyService,
            SecurityPinService securityPinService,
            AuditService auditService) {
        this.txHelper = txHelper;
        this.fixedDepositRepository = fixedDepositRepository;
        this.idempotencyService = idempotencyService;
        this.securityPinService = securityPinService;
        this.auditService = auditService;
    }

    public FixedDepositResponse openDeposit(
            Long userId,
            String idempotencyKey,
            OpenFixedDepositRequest request,
            String clientIp) {
        idempotencyService.validateKeyFormat(idempotencyKey);
        BigDecimal principal = MoneyUtil.parsePositiveAmount(request.principalAmount());
        String requestHash = idempotencyService.hashRequest(
                "FD|" + request.sourceAccountPublicId().trim()
                        + "|" + MoneyUtil.format(principal)
                        + "|" + request.tenureMonths()
        );

        var cached = idempotencyService.findCachedResponse(userId, idempotencyKey, requestHash, FixedDepositResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        securityPinService.verifyPin(userId, request.pin(), clientIp);
        FixedDepositResponse response = txHelper.openDepositTx(userId, idempotencyKey, requestHash, request);
        auditService.record(
                userId,
                "FIXED_DEPOSIT_OPENED",
                "FIXED_DEPOSIT",
                response.depositNumber(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Booked Fixed Deposit of ₹" + response.principalAmount() + " for " + response.tenureMonths() + " months",
                null
        );
        return response;
    }

    @Transactional(readOnly = true)
    public Page<FixedDepositResponse> listMine(Long userId, int page, int size) {
        return fixedDepositRepository
                .findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 50)))
                .map(txHelper::toResponse);
    }

    public FixedDepositResponse closeDeposit(Long userId, String publicId, String clientIp) {
        FixedDepositResponse settled = txHelper.settleDepositTx(userId, publicId);
        auditService.record(
                userId,
                "FIXED_DEPOSIT_SETTLED",
                "FIXED_DEPOSIT",
                settled.depositNumber(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Settled FD (" + settled.status() + ") principal ₹" + settled.principalAmount()
                        + " + interest ₹" + settled.accruedInterest(),
                null
        );
        return settled;
    }

    public int runInterestAccrual() {
        LocalDate todayIst = LocalDate.now(IST);
        List<FixedDeposit> active = fixedDepositRepository.findByStatusOrderByCreatedAtAsc(FixedDepositStatus.ACTIVE);
        int processed = 0;
        for (FixedDeposit fd : active) {
            if (txHelper.accrueAndSettleSingleTx(fd.getId(), todayIst)) {
                processed++;
            }
        }
        return processed;
    }
}
