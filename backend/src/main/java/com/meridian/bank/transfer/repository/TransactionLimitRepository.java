package com.meridian.bank.transfer.repository;

import com.meridian.bank.transfer.entity.TransactionLimit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TransactionLimitRepository extends JpaRepository<TransactionLimit, Long> {

    Optional<TransactionLimit> findByUserId(Long userId);
}
