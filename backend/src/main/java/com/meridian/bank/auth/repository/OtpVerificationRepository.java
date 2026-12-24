package com.meridian.bank.auth.repository;

import com.meridian.bank.auth.entity.OtpPurpose;
import com.meridian.bank.auth.entity.OtpVerification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface OtpVerificationRepository extends JpaRepository<OtpVerification, Long> {

    Optional<OtpVerification> findTopByEmailIgnoreCaseAndPurposeAndUsedFalseOrderByCreatedAtDesc(
            String email, OtpPurpose purpose);
}
