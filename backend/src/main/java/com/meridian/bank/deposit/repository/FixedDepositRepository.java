package com.meridian.bank.deposit.repository;

import com.meridian.bank.deposit.entity.FixedDeposit;
import com.meridian.bank.deposit.entity.FixedDepositStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FixedDepositRepository extends JpaRepository<FixedDeposit, Long> {

    @EntityGraph(attributePaths = {"sourceAccount"})
    Page<FixedDeposit> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "sourceAccount"})
    Optional<FixedDeposit> findByPublicIdAndUserId(String publicId, Long userId);

    @EntityGraph(attributePaths = {"user", "sourceAccount"})
    List<FixedDeposit> findByStatusOrderByCreatedAtAsc(FixedDepositStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT fd FROM FixedDeposit fd WHERE fd.id = :id")
    Optional<FixedDeposit> findByIdForUpdate(@Param("id") Long id);
}
