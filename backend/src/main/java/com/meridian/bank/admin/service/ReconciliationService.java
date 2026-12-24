package com.meridian.bank.admin.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.dto.AdminDtos.AccountBalanceMismatch;
import com.meridian.bank.admin.dto.AdminDtos.ReconciliationResponse;
import com.meridian.bank.common.util.MaskingUtil;
import com.meridian.bank.common.util.MoneyUtil;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ReconciliationService {

    private final AccountRepository accountRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    public ReconciliationService(
            AccountRepository accountRepository,
            LedgerEntryRepository ledgerEntryRepository) {
        this.accountRepository = accountRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
    }

    @Transactional(readOnly = true)
    public ReconciliationResponse runReconciliation() {
        BigDecimal completedDebits = MoneyUtil.scale(ledgerEntryRepository.sumCompletedDebits());
        BigDecimal completedCredits = MoneyUtil.scale(ledgerEntryRepository.sumCompletedCredits());
        BigDecimal debitCreditDiff = MoneyUtil.scale(completedDebits.subtract(completedCredits));

        List<Long> unbalancedTxIds = ledgerEntryRepository.findUnbalancedCompletedTransactionIds();

        Map<Long, BigDecimal> netByAccount = new HashMap<>();
        for (Object[] row : ledgerEntryRepository.computeNetBalanceGroupedByAccountId()) {
            Long accountId = (Long) row[0];
            BigDecimal net = row[1] instanceof BigDecimal bd ? bd : new BigDecimal(row[1].toString());
            netByAccount.put(accountId, MoneyUtil.scale(net));
        }

        List<Account> allAccounts = accountRepository.findAll();
        List<AccountBalanceMismatch> mismatches = new ArrayList<>();
        BigDecimal totalAllAccountBalances = MoneyUtil.scale(BigDecimal.ZERO);

        for (Account account : allAccounts) {
            BigDecimal stored = MoneyUtil.scale(account.getBalance());
            totalAllAccountBalances = MoneyUtil.scale(totalAllAccountBalances.add(stored));
            BigDecimal ledgerNet = netByAccount.getOrDefault(account.getId(), MoneyUtil.scale(BigDecimal.ZERO));
            if (stored.compareTo(ledgerNet) != 0) {
                if (mismatches.size() < 25) {
                    mismatches.add(new AccountBalanceMismatch(
                            account.getPublicId(),
                            MaskingUtil.maskAccountNumber(account.getAccountNumber()),
                            account.getAccountType(),
                            account.getStatus(),
                            MoneyUtil.format(stored),
                            MoneyUtil.format(ledgerNet),
                            MoneyUtil.format(stored.subtract(ledgerNet))
                    ));
                }
            }
        }

        boolean balanced = debitCreditDiff.compareTo(BigDecimal.ZERO) == 0
                && unbalancedTxIds.isEmpty()
                && mismatches.isEmpty()
                && totalAllAccountBalances.compareTo(BigDecimal.ZERO) == 0;

        return new ReconciliationResponse(
                balanced,
                allAccounts.size(),
                mismatches.size(),
                unbalancedTxIds.size(),
                MoneyUtil.format(completedDebits),
                MoneyUtil.format(completedCredits),
                MoneyUtil.format(debitCreditDiff),
                MoneyUtil.format(totalAllAccountBalances),
                mismatches,
                unbalancedTxIds.stream().limit(25).toList(),
                Instant.now().toString()
        );
    }
}
