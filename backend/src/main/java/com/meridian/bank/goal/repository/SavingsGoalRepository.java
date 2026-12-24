package com.meridian.bank.goal.repository;

import com.meridian.bank.goal.entity.SavingsGoal;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SavingsGoalRepository extends JpaRepository<SavingsGoal, Long> {

    @EntityGraph(attributePaths = {"sourceAccount"})
    List<SavingsGoal> findByUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"user", "sourceAccount"})
    Optional<SavingsGoal> findByPublicIdAndUserId(String publicId, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM SavingsGoal g WHERE g.id = :id")
    Optional<SavingsGoal> findByIdForUpdate(@Param("id") Long id);
}
