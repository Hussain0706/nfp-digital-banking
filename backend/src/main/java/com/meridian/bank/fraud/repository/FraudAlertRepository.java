package com.meridian.bank.fraud.repository;

import com.meridian.bank.fraud.entity.FraudAlert;
import com.meridian.bank.fraud.entity.FraudAlertStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudAlertRepository extends JpaRepository<FraudAlert, Long> {

    @EntityGraph(attributePaths = {"account", "account.user", "transaction", "reviewedBy"})
    Page<FraudAlert> findByStatusOrderByCreatedAtDesc(FraudAlertStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"account", "account.user", "transaction", "reviewedBy"})
    Page<FraudAlert> findAllByOrderByCreatedAtDesc(Pageable pageable);

    @EntityGraph(attributePaths = {"account", "account.user", "transaction", "reviewedBy"})
    Optional<FraudAlert> findDetailedByPublicId(String publicId);

    Optional<FraudAlert> findByPublicId(String publicId);

    long countByStatus(FraudAlertStatus status);
}
