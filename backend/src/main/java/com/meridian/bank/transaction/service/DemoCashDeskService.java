package com.meridian.bank.transaction.service;

import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.transaction.dto.CashDeskRequest;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.TransactionType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class DemoCashDeskService {

    private final boolean demoCashDeskEnabled;
    private final DemoCashDeskTxProcessor txProcessor;
    private final LedgerPostingService ledgerPostingService;

    public DemoCashDeskService(
            @Value("${app.bank.demo-cash-desk-enabled:false}") boolean demoCashDeskEnabled,
            DemoCashDeskTxProcessor txProcessor,
            LedgerPostingService ledgerPostingService) {
        this.demoCashDeskEnabled = demoCashDeskEnabled;
        this.txProcessor = txProcessor;
        this.ledgerPostingService = ledgerPostingService;
    }

    public TransactionSummaryResponse deposit(
            Long userId,
            String idempotencyKey,
            CashDeskRequest request,
            String clientIp) {
        return runWithFailureAudit(userId, idempotencyKey, request, TransactionType.DEPOSIT, clientIp);
    }

    public TransactionSummaryResponse withdraw(
            Long userId,
            String idempotencyKey,
            CashDeskRequest request,
            String clientIp) {
        return runWithFailureAudit(userId, idempotencyKey, request, TransactionType.WITHDRAWAL, clientIp);
    }

    // Runs outside the inner @Transactional method so FOR UPDATE locks are released before recording FAILED attempts.
    private TransactionSummaryResponse runWithFailureAudit(
            Long userId,
            String idempotencyKey,
            CashDeskRequest request,
            TransactionType type,
            String clientIp) {
        if (!demoCashDeskEnabled) {
            throw new BankException(
                    HttpStatus.FORBIDDEN,
                    ErrorCode.DEMO_CASH_DESK_DISABLED,
                    "Demo cash desk operations are disabled in this environment."
            );
        }
        try {
            return txProcessor.execute(userId, idempotencyKey, request, type, clientIp);
        } catch (DemoCashDeskTxProcessor.FailedTxContextException ex) {
            BankException bankEx = ex.getCauseException();
            ledgerPostingService.recordFailedAttempt(
                    ex.getFromAccountId(),
                    ex.getToAccountId(),
                    userId,
                    type,
                    ex.getAmount(),
                    ex.getDescription(),
                    bankEx.getErrorCode().name(),
                    bankEx.getMessage()
            );
            throw bankEx;
        }
    }
}
