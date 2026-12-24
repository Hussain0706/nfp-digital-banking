package com.meridian.bank.transaction.repository;

import com.meridian.bank.transaction.entity.Transaction;
import com.meridian.bank.transaction.entity.TransactionStatus;
import com.meridian.bank.transaction.entity.TransactionType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface TransactionRepository extends JpaRepository<Transaction, Long>, JpaSpecificationExecutor<Transaction> {

    @Override
    @EntityGraph(attributePaths = {"fromAccount", "fromAccount.user", "toAccount", "toAccount.user", "initiatedBy"})
    Page<Transaction> findAll(Specification<Transaction> spec, Pageable pageable);

    Optional<Transaction> findByReference(String reference);

    long countByStatus(TransactionStatus status);

    @Query("""
            SELECT COALESCE(SUM(t.amount), 0)
            FROM Transaction t
            WHERE t.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
            """)
    BigDecimal sumAllCompletedAmounts();

    @Query("""
            SELECT t FROM Transaction t
            WHERE t.createdAt >= :fromInclusive AND t.createdAt < :toExclusive
            ORDER BY t.createdAt ASC
            """)
    List<Transaction> findAllCreatedInRange(
            @Param("fromInclusive") Instant fromInclusive,
            @Param("toExclusive") Instant toExclusive
    );

    @Query("""
            SELECT COUNT(t) FROM Transaction t
            WHERE t.status = :status
              AND t.transactionType = :type
              AND t.createdAt >= :fromInclusive AND t.createdAt < :toExclusive
            """)
    long countByStatusAndTypeInRange(
            @Param("status") TransactionStatus status,
            @Param("type") TransactionType type,
            @Param("fromInclusive") Instant fromInclusive,
            @Param("toExclusive") Instant toExclusive
    );

    @EntityGraph(attributePaths = {"fromAccount", "fromAccount.user", "toAccount", "toAccount.user"})
    Optional<Transaction> findDetailedByReference(String reference);

    @Query("""
            SELECT t FROM Transaction t
            WHERE t.fromAccount.id = :accountId OR t.toAccount.id = :accountId
            ORDER BY t.createdAt DESC
            """)
    Page<Transaction> findByAccountId(@Param("accountId") Long accountId, Pageable pageable);

    @Query("""
            SELECT COALESCE(SUM(t.amount), 0)
            FROM Transaction t
            WHERE t.fromAccount.user.id = :userId
              AND t.transactionType = com.meridian.bank.transaction.entity.TransactionType.INTERNAL_TRANSFER
              AND t.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
              AND t.completedAt >= :since
            """)
    BigDecimal sumCompletedTransferDebitsSince(@Param("userId") Long userId, @Param("since") Instant since);

    @Query("""
            SELECT COUNT(t), COALESCE(SUM(t.amount), 0)
            FROM Transaction t
            WHERE t.fromAccount.user.id = :userId
              AND t.transactionType = com.meridian.bank.transaction.entity.TransactionType.INTERNAL_TRANSFER
              AND t.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
              AND t.completedAt >= :since
            """)
    List<Object[]> summarizeCompletedTransferDebitsSince(@Param("userId") Long userId, @Param("since") Instant since);

    @Query("""
            SELECT COUNT(t)
            FROM Transaction t
            WHERE t.fromAccount.user.id = :userId
              AND t.toAccount.id = :toAccountId
              AND t.transactionType = com.meridian.bank.transaction.entity.TransactionType.INTERNAL_TRANSFER
              AND t.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
              AND t.completedAt >= :since
            """)
    long countCompletedTransfersToAccountSince(
            @Param("userId") Long userId,
            @Param("toAccountId") Long toAccountId,
            @Param("since") Instant since
    );

    @Query("""
            SELECT COUNT(t)
            FROM Transaction t
            WHERE t.fromAccount.user.id = :userId
              AND t.transactionType = com.meridian.bank.transaction.entity.TransactionType.INTERNAL_TRANSFER
              AND t.status = com.meridian.bank.transaction.entity.TransactionStatus.COMPLETED
              AND t.completedAt >= :since
            """)
    long countCompletedTransfersSince(@Param("userId") Long userId, @Param("since") Instant since);

    @Query(
            value = """
                    SELECT t FROM Transaction t
                    JOIN FETCH t.fromAccount fa
                    JOIN FETCH t.toAccount ta
                    WHERE t.transactionType = com.meridian.bank.transaction.entity.TransactionType.INTERNAL_TRANSFER
                      AND (fa.user.id = :userId OR ta.user.id = :userId)
                    ORDER BY t.createdAt DESC, t.id DESC
                    """,
            countQuery = """
                    SELECT COUNT(t) FROM Transaction t
                    WHERE t.transactionType = com.meridian.bank.transaction.entity.TransactionType.INTERNAL_TRANSFER
                      AND (t.fromAccount.user.id = :userId OR t.toAccount.user.id = :userId)
                    """
    )
    Page<Transaction> findTransferHistoryForUser(@Param("userId") Long userId, Pageable pageable);
}
