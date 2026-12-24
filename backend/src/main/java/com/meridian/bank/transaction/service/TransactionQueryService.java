package com.meridian.bank.transaction.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.transaction.dto.TransactionDetailResponse;
import com.meridian.bank.transaction.dto.TransactionSummaryResponse;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import com.meridian.bank.transaction.repository.TransactionRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class TransactionQueryService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AccountRepository accountRepository;

    public TransactionQueryService(
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AccountRepository accountRepository) {
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.accountRepository = accountRepository;
    }

    @Transactional(readOnly = true)
    public Page<TransactionSummaryResponse> searchMyTransactions(
            Long userId,
            String queryText,
            String accountPublicId,
            TransactionType type,
            TransactionStatus status,
            LocalDate fromDate,
            LocalDate toDate,
            BigDecimal minAmount,
            BigDecimal maxAmount,
            int page,
            int size) {
        if (fromDate != null && toDate != null && fromDate.isAfter(toDate)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "From date cannot be after To date."
            );
        }
        if (minAmount != null && maxAmount != null && minAmount.compareTo(maxAmount) > 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.VALIDATION_ERROR,
                    "Minimum amount cannot exceed maximum amount."
            );
        }

        Long scopedAccountId = null;
        if (accountPublicId != null && !accountPublicId.isBlank()) {
            scopedAccountId = accountRepository.findIdByPublicIdAndUserId(accountPublicId.trim(), userId)
                    .orElseThrow(() -> new BankException(
                            HttpStatus.NOT_FOUND,
                            ErrorCode.RESOURCE_NOT_FOUND,
                            "Account not found."
                    ));
        }

        Instant fromInstant = fromDate != null ? fromDate.atStartOfDay(IST).toInstant() : null;
        Instant toExclusive = toDate != null ? toDate.plusDays(1).atStartOfDay(IST).toInstant() : null;
        String normalizedQuery = (queryText != null && !queryText.isBlank()) ? queryText.trim().toLowerCase() : null;
        Long filterAccountId = scopedAccountId;

        Specification<Transaction> spec = (root, criteriaQuery, cb) -> {
            if (criteriaQuery != null && !Long.class.equals(criteriaQuery.getResultType())
                    && !long.class.equals(criteriaQuery.getResultType())) {
                root.fetch("fromAccount", JoinType.INNER);
                root.fetch("toAccount", JoinType.INNER);
            }

            List<Predicate> predicates = new ArrayList<>();
            Join<Transaction, Account> fromJoin = root.join("fromAccount", JoinType.INNER);
            Join<Transaction, Account> toJoin = root.join("toAccount", JoinType.INNER);

            if (filterAccountId != null) {
                predicates.add(cb.or(
                        cb.equal(fromJoin.get("id"), filterAccountId),
                        cb.equal(toJoin.get("id"), filterAccountId)
                ));
            } else {
                predicates.add(cb.or(
                        cb.equal(fromJoin.get("user").get("id"), userId),
                        cb.equal(toJoin.get("user").get("id"), userId)
                ));
            }

            if (normalizedQuery != null) {
                String pattern = "%" + normalizedQuery + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("reference")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("description"), "")), pattern)
                ));
            }
            if (type != null) {
                predicates.add(cb.equal(root.get("transactionType"), type));
            }
            if (status != null) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (fromInstant != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromInstant));
            }
            if (toExclusive != null) {
                predicates.add(cb.lessThan(root.get("createdAt"), toExclusive));
            }
            if (minAmount != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("amount"), minAmount));
            }
            if (maxAmount != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("amount"), maxAmount));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 50);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        Page<Transaction> result = transactionRepository.findAll(spec, pageable);

        if (result.isEmpty()) {
            return result.map(tx -> null);
        }

        List<Long> txIds = result.getContent().stream().map(Transaction::getId).toList();
        Map<Long, List<LedgerEntry>> entriesByTx = ledgerEntryRepository.findByTransactionIdIn(txIds)
                .stream()
                .collect(Collectors.groupingBy(e -> e.getTransaction().getId()));

        return result.map(tx -> toSummary(userId, filterAccountId, tx, entriesByTx.getOrDefault(tx.getId(), List.of())));
    }

    @Transactional(readOnly = true)
    public TransactionDetailResponse getMyTransactionDetail(Long userId, String reference) {
        Transaction tx = transactionRepository.findDetailedByReference(reference.trim())
                .orElseThrow(() -> new BankException(
                        HttpStatus.NOT_FOUND,
                        ErrorCode.RESOURCE_NOT_FOUND,
                        "Transaction not found."
                ));

        boolean ownsFrom = tx.getFromAccount().getUser() != null && tx.getFromAccount().getUser().getId().equals(userId);
        boolean ownsTo = tx.getToAccount().getUser() != null && tx.getToAccount().getUser().getId().equals(userId);
        if (!ownsFrom && !ownsTo) {
            throw new BankException(
                    HttpStatus.NOT_FOUND,
                    ErrorCode.RESOURCE_NOT_FOUND,
                    "Transaction not found."
            );
        }

        List<LedgerEntry> entries = ledgerEntryRepository.findByTransactionIdOrderByIdAsc(tx.getId());
        boolean isDebitForViewer = ownsFrom && (!ownsTo || tx.getTransactionType() != TransactionType.DEPOSIT);
        LedgerEntryType expectedEntryType = isDebitForViewer ? LedgerEntryType.DEBIT : LedgerEntryType.CREDIT;
        String balanceAfter = entries.stream()
                .filter(e -> e.getEntryType() == expectedEntryType)
                .findFirst()
                .map(e -> MoneyUtil.format(e.getBalanceAfter()))
                .orElse(null);

        Account counterparty = isDebitForViewer ? tx.getToAccount() : tx.getFromAccount();
        String counterpartyMasked = counterparty.getAccountType() == AccountType.SYSTEM
                ? "Demo Cash Desk"
                : MaskingUtil.maskAccountNumber(counterparty.getAccountNumber());

        List<TransactionDetailResponse.LedgerLineItem> lineItems = entries.stream()
                .map(e -> new TransactionDetailResponse.LedgerLineItem(
                        e.getAccount().getAccountType() == AccountType.SYSTEM
                                ? e.getAccount().getSystemAccountCode().name()
                                : MaskingUtil.maskAccountNumber(e.getAccount().getAccountNumber()),
                        e.getEntryType(),
                        MoneyUtil.format(e.getAmount()),
                        MoneyUtil.format(e.getBalanceAfter())
                ))
                .toList();

        return new TransactionDetailResponse(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                isDebitForViewer ? "DEBIT" : "CREDIT",
                MoneyUtil.format(tx.getAmount()),
                balanceAfter,
                tx.getFromAccount().getAccountType() == AccountType.SYSTEM
                        ? "Demo Cash Desk"
                        : MaskingUtil.maskAccountNumber(tx.getFromAccount().getAccountNumber()),
                tx.getToAccount().getAccountType() == AccountType.SYSTEM
                        ? "Demo Cash Desk"
                        : MaskingUtil.maskAccountNumber(tx.getToAccount().getAccountNumber()),
                counterpartyMasked,
                tx.getDescription(),
                tx.getCategory(),
                tx.getFailureCode(),
                tx.getFailureReason(),
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null,
                tx.getCreatedAt().toString(),
                lineItems
        );
    }

    private TransactionSummaryResponse toSummary(
            Long userId,
            Long scopedAccountId,
            Transaction tx,
            List<LedgerEntry> entries) {
        Account from = tx.getFromAccount();
        Account to = tx.getToAccount();

        boolean isDebit;
        if (scopedAccountId != null) {
            isDebit = from.getId().equals(scopedAccountId);
        } else {
            boolean ownsFrom = from.getUser() != null && from.getUser().getId().equals(userId);
            isDebit = ownsFrom;
        }

        LedgerEntryType expectedEntry = isDebit ? LedgerEntryType.DEBIT : LedgerEntryType.CREDIT;
        String balanceAfter = entries.stream()
                .filter(e -> e.getEntryType() == expectedEntry)
                .findFirst()
                .map(e -> MoneyUtil.format(e.getBalanceAfter()))
                .orElse(null);

        Account counterparty = isDebit ? to : from;
        String counterpartyMasked = counterparty.getAccountType() == AccountType.SYSTEM
                ? "Demo Cash Desk"
                : MaskingUtil.maskAccountNumber(counterparty.getAccountNumber());

        return new TransactionSummaryResponse(
                tx.getPublicId(),
                tx.getReference(),
                tx.getTransactionType(),
                tx.getStatus(),
                isDebit ? "DEBIT" : "CREDIT",
                MoneyUtil.format(tx.getAmount()),
                balanceAfter,
                tx.getDescription(),
                tx.getCategory(),
                counterpartyMasked,
                tx.getCompletedAt() != null ? tx.getCompletedAt().toString() : null,
                tx.getCreatedAt().toString()
        );
    }
}
