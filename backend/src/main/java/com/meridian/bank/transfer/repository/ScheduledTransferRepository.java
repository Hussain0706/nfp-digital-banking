package com.meridian.bank.transfer.repository;

import com.meridian.bank.transfer.entity.ScheduledTransfer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ScheduledTransferRepository extends JpaRepository<ScheduledTransfer, Long> {

    @EntityGraph(attributePaths = {"fromAccount", "beneficiary"})
    Page<ScheduledTransfer> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"user", "fromAccount", "beneficiary"})
    Optional<ScheduledTransfer> findByPublicIdAndUserId(String publicId, Long userId);

    @EntityGraph(attributePaths = {"user", "fromAccount", "beneficiary"})
    @Query("SELECT st FROM ScheduledTransfer st WHERE st.id = :id")
    Optional<ScheduledTransfer> findDetailedById(@Param("id") Long id);

    @Query(
            value = """
                    SELECT id FROM scheduled_transfers
                    WHERE status = 'ACTIVE' AND next_run_at <= :now
                    ORDER BY next_run_at ASC
                    LIMIT 20
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<Long> findDueIdsForUpdateSkipLocked(@Param("now") Instant now);
}
