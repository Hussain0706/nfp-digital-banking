package com.meridian.bank.transaction.service;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.transaction.entity.LedgerEntry;
import com.meridian.bank.transaction.entity.LedgerEntryType;
import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.repository.LedgerEntryRepository;
import com.meridian.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
public class LedgerPostingService {

    private final TransactionRepository transactionRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final AccountRepository accountRepository;
    private final UserRepository userRepository;
    private final TransactionReferenceGenerator referenceGenerator;

    public LedgerPostingService(
            TransactionRepository transactionRepository,
            LedgerEntryRepository ledgerEntryRepository,
            AccountRepository accountRepository,
            UserRepository userRepository,
            TransactionReferenceGenerator referenceGenerator) {
        this.transactionRepository = transactionRepository;
        this.ledgerEntryRepository = ledgerEntryRepository;
        this.accountRepository = accountRepository;
        this.userRepository = userRepository;
        this.referenceGenerator = referenceGenerator;
    }

    // Writes a completed transaction along with balanced DEBIT and CREDIT ledger entries and updates account balances.
    @Transactional
    public Transaction postBalancedMovement(
            Account debitAccount,
            Account creditAccount,
            User initiator,
            TransactionType type,
            BigDecimal amount,
            String description,
            String category) {
        String reference = referenceGenerator.generateUnique();
        Transaction tx = new Transaction(reference, debitAccount, creditAccount, initiator, type, amount, description);
        tx.setCategory(category);
        tx.transitionTo(TransactionStatus.COMPLETED);
        tx = transactionRepository.save(tx);

        BigDecimal debitNewBalance = debitAccount.getBalance().subtract(amount);
        BigDecimal creditNewBalance = creditAccount.getBalance().add(amount);

        debitAccount.setBalance(debitNewBalance);
        creditAccount.setBalance(creditNewBalance);
        accountRepository.saveAll(List.of(debitAccount, creditAccount));

        LedgerEntry debitLine = new LedgerEntry(tx, debitAccount, LedgerEntryType.DEBIT, amount, debitNewBalance);
        LedgerEntry creditLine = new LedgerEntry(tx, creditAccount, LedgerEntryType.CREDIT, amount, creditNewBalance);

        // Enforce double-entry invariant before persisting.
        if (debitLine.getAmount().compareTo(creditLine.getAmount()) != 0) {
            throw new IllegalStateException("Ledger imbalance detected for transaction " + reference);
        }

        ledgerEntryRepository.saveAll(List.of(debitLine, creditLine));
        return tx;
    }

    // Records a FAILED transaction attempt in an independent transaction so rolled-back transfers stay audited.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailedAttempt(
            Long fromAccountId,
            Long toAccountId,
            Long initiatorUserId,
            TransactionType type,
            BigDecimal amount,
            String description,
            String failureCode,
            String failureReason) {
        if (fromAccountId == null || toAccountId == null || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        // Acquire accounts in ascending ID order so FK S-locks on INSERT never invert against transfer locks.
        long firstId = Math.min(fromAccountId, toAccountId);
        long secondId = Math.max(fromAccountId, toAccountId);
        Account first = accountRepository.findByIdForUpdate(firstId).orElse(null);
        Account second = firstId == secondId ? first : accountRepository.findByIdForUpdate(secondId).orElse(null);
        if (first == null || second == null) {
            return;
        }
        Account from = first.getId().equals(fromAccountId) ? first : second;
        Account to = first.getId().equals(toAccountId) ? first : second;
        User initiator = initiatorUserId != null ? userRepository.findById(initiatorUserId).orElse(null) : null;
        Transaction failed = new Transaction(
                referenceGenerator.generateUnique(),
                from,
                to,
                initiator,
                type,
                amount,
                description
        );
        failed.markFailed(failureCode, failureReason);
        transactionRepository.save(failed);
    }
}
