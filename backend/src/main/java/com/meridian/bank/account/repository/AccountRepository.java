package com.meridian.bank.account.repository;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.entity.SystemAccountCode;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    List<Account> findByUserIdOrderByCreatedAtAsc(Long userId);

    List<Account> findByUserIdIn(Collection<Long> userIds);

    @Override
    @EntityGraph(attributePaths = "user")
    List<Account> findAll();

    long countByAccountType(AccountType accountType);

    long countByAccountTypeAndStatus(AccountType accountType, AccountStatus status);

    @Query("SELECT COALESCE(SUM(a.balance), 0) FROM Account a WHERE a.accountType = :accountType")
    BigDecimal sumBalanceByAccountType(@Param("accountType") AccountType accountType);

    @Query("SELECT COALESCE(SUM(a.balance), 0) FROM Account a")
    BigDecimal sumAllBalances();

    Optional<Account> findByPublicId(String publicId);

    Optional<Account> findByPublicIdAndUserId(String publicId, Long userId);

    Optional<Account> findByAccountNumber(String accountNumber);

    Optional<Account> findBySystemAccountCode(SystemAccountCode systemAccountCode);

    // Scalar ID lookups avoid loading Account entities into L1 cache prior to SELECT ... FOR UPDATE.
    @Query("SELECT a.id FROM Account a WHERE a.publicId = :publicId AND a.user.id = :userId")
    Optional<Long> findIdByPublicIdAndUserId(@Param("publicId") String publicId, @Param("userId") Long userId);

    @Query("SELECT a.id FROM Account a WHERE a.accountNumber = :accountNumber")
    Optional<Long> findIdByAccountNumber(@Param("accountNumber") String accountNumber);

    @Query("SELECT a.id FROM Account a WHERE a.systemAccountCode = :code")
    Optional<Long> findIdBySystemAccountCode(@Param("code") SystemAccountCode code);

    // Locks a single account row via primary-key point lookup (avoids IN-list scan/gap-lock quirks).
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id = :id")
    Optional<Account> findByIdForUpdate(@Param("id") Long id);

    // Locks accounts in deterministic ascending ID order to prevent deadlocks on concurrent transfers.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Account a WHERE a.id IN :ids ORDER BY a.id ASC")
    List<Account> findAllByIdInForUpdate(@Param("ids") List<Long> ids);
}
