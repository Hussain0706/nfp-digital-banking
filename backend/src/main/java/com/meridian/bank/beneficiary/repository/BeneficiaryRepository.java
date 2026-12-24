package com.meridian.bank.beneficiary.repository;

import com.meridian.bank.beneficiary.entity.Beneficiary;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BeneficiaryRepository extends JpaRepository<Beneficiary, Long> {

    List<Beneficiary> findByUserIdAndDeletedFalseOrderByCreatedAtDesc(Long userId);

    Optional<Beneficiary> findByPublicIdAndUserIdAndDeletedFalse(String publicId, Long userId);

    Optional<Beneficiary> findByUserIdAndAccountNumber(Long userId, String accountNumber);

    Optional<Beneficiary> findByUserIdAndAccountNumberAndDeletedFalse(Long userId, String accountNumber);
}
