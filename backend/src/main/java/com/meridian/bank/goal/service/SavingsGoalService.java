package com.meridian.bank.goal.service;

import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.service.AuditService;
import com.meridian.bank.auth.service.SecurityPinService;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.goal.dto.SavingsGoalDtos.ContributeGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.CreateGoalRequest;
import com.meridian.bank.goal.dto.SavingsGoalDtos.SavingsGoalResponse;
import com.meridian.bank.goal.repository.SavingsGoalRepository;
import com.meridian.bank.transfer.service.IdempotencyService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class SavingsGoalService {

    private final SavingsGoalTxHelper txHelper;
    private final SavingsGoalRepository goalRepository;
    private final IdempotencyService idempotencyService;
    private final SecurityPinService securityPinService;
    private final AuditService auditService;

    public SavingsGoalService(
            SavingsGoalTxHelper txHelper,
            SavingsGoalRepository goalRepository,
            IdempotencyService idempotencyService,
            SecurityPinService securityPinService,
            AuditService auditService) {
        this.txHelper = txHelper;
        this.goalRepository = goalRepository;
        this.idempotencyService = idempotencyService;
        this.securityPinService = securityPinService;
        this.auditService = auditService;
    }

    public SavingsGoalResponse create(Long userId, CreateGoalRequest request, String clientIp) {
        SavingsGoalResponse created = txHelper.createGoalTx(userId, request);
        auditService.record(
                userId,
                "SAVINGS_GOAL_CREATED",
                "SAVINGS_GOAL",
                created.publicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Created goal '" + created.name() + "' target ₹" + created.targetAmount(),
                null
        );
        return created;
    }

    @Transactional(readOnly = true)
    public List<SavingsGoalResponse> listMine(Long userId) {
        return goalRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(txHelper::toResponse)
                .toList();
    }

    public SavingsGoalResponse contribute(
            Long userId,
            String goalPublicId,
            String idempotencyKey,
            ContributeGoalRequest request,
            String clientIp) {
        idempotencyService.validateKeyFormat(idempotencyKey);
        BigDecimal amount = MoneyUtil.parsePositiveAmount(request.amount());
        String requestHash = idempotencyService.hashRequest(
                "GOAL|" + goalPublicId.trim() + "|" + MoneyUtil.format(amount)
        );
        var cached = idempotencyService.findCachedResponse(userId, idempotencyKey, requestHash, SavingsGoalResponse.class);
        if (cached.isPresent()) {
            return cached.get();
        }

        securityPinService.verifyPin(userId, request.pin(), clientIp);
        SavingsGoalResponse updated = txHelper.contributeTx(userId, goalPublicId, idempotencyKey, requestHash, amount);
        auditService.record(
                userId,
                "SAVINGS_GOAL_CONTRIBUTION",
                "SAVINGS_GOAL",
                updated.publicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Contributed ₹" + MoneyUtil.format(amount) + " to '" + updated.name() + "'",
                "status=" + updated.status() + ",current=" + updated.currentAmount()
        );
        return updated;
    }

    public SavingsGoalResponse cancelAndRelease(Long userId, String goalPublicId, String clientIp) {
        SavingsGoalResponse released = txHelper.cancelAndReleaseTx(userId, goalPublicId);
        auditService.record(
                userId,
                "SAVINGS_GOAL_RELEASED",
                "SAVINGS_GOAL",
                released.publicId(),
                clientIp,
                AuditOutcome.SUCCESS,
                "Released and cancelled goal '" + released.name() + "'",
                null
        );
        return released;
    }
}
