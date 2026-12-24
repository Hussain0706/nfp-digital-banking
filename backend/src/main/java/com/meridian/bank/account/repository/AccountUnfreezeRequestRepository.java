package com.meridian.bank.account.repository;

import com.meridian.bank.account.entity.AccountUnfreezeRequest;
import com.meridian.bank.account.entity.UnfreezeRequestStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AccountUnfreezeRequestRepository extends JpaRepository<AccountUnfreezeRequest, Long> {

    boolean existsByAccountIdAndStatus(Long accountId, UnfreezeRequestStatus status);

    @EntityGraph(attributePaths = {"account", "account.user", "requestedBy", "decidedBy"})
    Optional<AccountUnfreezeRequest> findByPublicId(String publicId);

    @EntityGraph(attributePaths = {"account", "account.user", "requestedBy", "decidedBy"})
    Page<AccountUnfreezeRequest> findByStatusOrderByCreatedAtAsc(UnfreezeRequestStatus status, Pageable pageable);

    @EntityGraph(attributePaths = {"account", "account.user", "requestedBy", "decidedBy"})
    Page<AccountUnfreezeRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    long countByStatus(UnfreezeRequestStatus status);
}
