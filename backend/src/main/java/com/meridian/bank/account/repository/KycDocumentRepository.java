package com.meridian.bank.account.repository;

import com.meridian.bank.account.entity.KycDocument;
import com.meridian.bank.account.entity.KycReviewStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface KycDocumentRepository extends JpaRepository<KycDocument, Long> {

    List<KycDocument> findByUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = "user")
    Page<KycDocument> findByStatusOrderByCreatedAtAsc(KycReviewStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    Optional<KycDocument> findByPublicId(String publicId);

    long countByStatus(KycReviewStatus status);
}
