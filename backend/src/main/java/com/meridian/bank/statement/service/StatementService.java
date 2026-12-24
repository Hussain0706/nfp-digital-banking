package com.meridian.bank.statement.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.statement.dto.StatementSummaryResponse;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Service
public class StatementService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final AccountRepository accountRepository;
    private final CustomerProfileRepository profileRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public StatementService(
            AccountRepository accountRepository,
            CustomerProfileRepository profileRepository,
            LedgerEntryRepository ledgerEntryRepository) {
        this.accountRepository = accountRepository;
        this.profileRepository = profileRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    @Transactional(readOnly = true)
    public StatementSummaryResponse buildStatementSummary(
            Long userId,
            String accountPublicId,
            LocalDate fromDate,
            LocalDate toDate) {
        LocalDate effectiveTo = toDate != null ? toDate : LocalDate.now(IST);
        LocalDate effectiveFrom = fromDate != null ? fromDate : effectiveTo.withDayOfMonth(1);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Statement start date cannot be after end date."
            );
        }

        Account account;
        if (accountPublicId != null && !accountPublicId.isBlank()) {
            account = accountRepository.findByPublicIdAndUserId(accountPublicId.trim(), userId)
                    .orElseThrow(() -> new BankException(
                            HttpStatus.NOT_FOUND,
                            ErrorCode.RESOURCE_NOT_FOUND,
                            "Account not found."
                    ));
        } else {
            account = accountRepository.findByUserIdOrderByCreatedAtAsc(userId).stream()
                    .findFirst()
                    .orElseThrow(() -> new BankException(
                            HttpStatus.NOT_FOUND,
                            ErrorCode.RESOURCE_NOT_FOUND,
                            "No savings account found for statement generation."
                    ));
        }

        Instant fromInstant = effectiveFrom.atStartOfDay(IST).toInstant();
        Instant toExclusive = effectiveTo.plusDays(1).atStartOfDay(IST).toInstant();

        BigDecimal openingBalance = ledgerEntryRepository
                .findTopByAccountIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(account.getId(), fromInstant)
                .map(e -> MoneyUtil.scale(e.getBalanceAfter()))
                .orElse(MoneyUtil.scale(BigDecimal.ZERO));

        List<LedgerEntry> entries = ledgerEntryRepository
                .findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
                        account.getId(),
                        fromInstant,
                        toExclusive
                );

        BigDecimal totalCredits = MoneyUtil.scale(BigDecimal.ZERO);
        BigDecimal totalDebits = MoneyUtil.scale(BigDecimal.ZERO);
        List<StatementSummaryResponse.StatementLineItem> lines = new ArrayList<>(entries.size());

        for (LedgerEntry entry : entries) {
            Transaction tx = entry.getTransaction();
            boolean isCredit = entry.getEntryType() == LedgerEntryType.CREDIT;
            BigDecimal amt = MoneyUtil.scale(entry.getAmount());
            if (isCredit) {
                totalCredits = totalCredits.add(amt);
            } else {
                totalDebits = totalDebits.add(amt);
            }
            Account counterparty = isCredit ? tx.getFromAccount() : tx.getToAccount();
            String counterpartyMasked = counterparty.getAccountType() == AccountType.SYSTEM
                    ? "Demo Cash Desk"
                    : MaskingUtil.maskAccountNumber(counterparty.getAccountNumber());

            lines.add(new StatementSummaryResponse.StatementLineItem(
                    entry.getCreatedAt().toString(),
                    tx.getReference(),
                    tx.getTransactionType(),
                    tx.getDescription() != null ? tx.getDescription() : tx.getTransactionType().name(),
                    counterpartyMasked,
                    isCredit ? "CREDIT" : "DEBIT",
                    isCredit ? "" : MoneyUtil.format(amt),
                    isCredit ? MoneyUtil.format(amt) : "",
                    MoneyUtil.format(entry.getBalanceAfter())
            ));
        }

        BigDecimal closingBalance = entries.isEmpty()
                ? openingBalance
                : MoneyUtil.scale(entries.get(entries.size() - 1).getBalanceAfter());

        // Verify ledger mathematical consistency: opening + credits - debits == closing.
        BigDecimal expectedClosing = openingBalance.add(totalCredits).subtract(totalDebits);
        if (expectedClosing.compareTo(closingBalance) != 0) {
            throw new IllegalStateException("Statement running balance mismatch for account " + account.getPublicId());
        }

        String holderName = profileRepository.findByUserId(userId)
                .map(CustomerProfile::getFirstName)
                .flatMap(first -> profileRepository.findByUserId(userId)
                        .map(p -> (p.getFirstName() + " " + p.getLastName()).trim()))
                .orElse("NFP Customer");

        return new StatementSummaryResponse(
                account.getPublicId(),
                MaskingUtil.maskAccountNumber(account.getAccountNumber()),
                account.getIfscCode(),
                account.getBranchName(),
                holderName,
                effectiveFrom.toString(),
                effectiveTo.toString(),
                MoneyUtil.format(openingBalance),
                MoneyUtil.format(totalCredits),
                MoneyUtil.format(totalDebits),
                MoneyUtil.format(closingBalance),
                lines.size(),
                lines
        );
    }
}
