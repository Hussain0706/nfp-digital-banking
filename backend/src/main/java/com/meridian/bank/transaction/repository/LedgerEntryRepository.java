package com.meridian.bank.transaction.repository;

import com.meridian.bank.transaction.entity.LedgerEntry;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    @EntityGraph(attributePaths = {"account", "account.user"})
    List<LedgerEntry> findByTransactionIdOrderByIdAsc(Long transactionId);

    @EntityGraph(attributePaths = {"account", "account.user"})
    List<LedgerEntry> findByTransactionIdIn(Collection<Long> transactionIds);

    List<LedgerEntry> findByAccountIdOrderByCreatedAtAscIdAsc(Long accountId);

    @EntityGraph(attributePaths = {"transaction", "transaction.fromAccount", "transaction.toAccount"})
    List<LedgerEntry> findByAccountIdOrderByCreatedAtDescIdDesc(Long accountId, Pageable pageable);

    @EntityGraph(attributePaths = {"transaction", "transaction.fromAccount", "transaction.toAccount"})
    List<LedgerEntry> findByAccountIdOrderByCreatedAtDescIdDesc(Long accountId);

    @EntityGraph(attributePaths = {"transaction", "transaction.fromAccount", "transaction.toAccount"})
    List<LedgerEntry> findByAccountIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(
            Long accountId,
            Instant fromInclusive,
            Instant toExclusive
    );

    Optional<LedgerEntry> findTopByAccountIdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(
            Long accountId,
            Instant before
    );

    @Query("""
            SELECT COALESCE(SUM(CASE WHEN l.entryType = 'CREDIT' THEN l.amount ELSE -l.amount END), 0)
            FROM LedgerEntry l
            WHERE l.account.id = :accountId
            """)
    BigDecimal computeNetBalanceByAccountId(@Param("accountId") Long accountId);

    @Query("""
            SELECT COALESCE(SUM(l.amount), 0)
            FROM LedgerEntry l
            WHERE l.entryType = com.meridian.bank.transaction.entity.LedgerEntryType.DEBIT
              AND l.transaction.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
            """)
    BigDecimal sumCompletedDebits();

    @Query("""
            SELECT COALESCE(SUM(l.amount), 0)
            FROM LedgerEntry l
            WHERE l.entryType = com.meridian.bank.transaction.entity.LedgerEntryType.CREDIT
              AND l.transaction.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
            """)
    BigDecimal sumCompletedCredits();

    @Query("""
            SELECT l.account.id,
                   COALESCE(SUM(CASE WHEN l.entryType = com.meridian.bank.transaction.entity.LedgerEntryType.CREDIT THEN l.amount ELSE -l.amount END), 0)
            FROM LedgerEntry l
            GROUP BY l.account.id
            """)
    List<Object[]> computeNetBalanceGroupedByAccountId();

    @Query("""
            SELECT l.transaction.id
            FROM LedgerEntry l
            WHERE l.transaction.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
            GROUP BY l.transaction.id
            HAVING COALESCE(SUM(CASE WHEN l.entryType = com.meridian.bank.transaction.entity.LedgerEntryType.DEBIT THEN l.amount ELSE -l.amount END), 0) <> 0
            """)
    List<Long> findUnbalancedCompletedTransactionIds();
}
