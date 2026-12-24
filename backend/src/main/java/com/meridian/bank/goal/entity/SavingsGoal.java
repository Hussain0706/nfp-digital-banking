package com.meridian.bank.goal.entity;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "savings_goals")
public class SavingsGoal extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_account_id", nullable = false, updatable = false)
    private Account sourceAccount;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "target_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal targetAmount;

    @Column(name = "current_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal currentAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);

    @Column(name = "target_date")
    private LocalDate targetDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private SavingsGoalStatus status = SavingsGoalStatus.ACTIVE;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected SavingsGoal() {
    }

    public SavingsGoal(
            User user,
            Account sourceAccount,
            String name,
            BigDecimal targetAmount,
            LocalDate targetDate) {
        this.user = user;
        this.sourceAccount = sourceAccount;
        this.name = name;
        this.targetAmount = targetAmount.setScale(2, RoundingMode.HALF_EVEN);
        this.targetDate = targetDate;
    }

    @PrePersist
    void ensurePublicId() {
        if (this.publicId == null) {
            this.publicId = UUID.randomUUID().toString();
        }
    }

    public Long getId() {
        return id;
    }

    public String getPublicId() {
        return publicId;
    }

    public User getUser() {
        return user;
    }

    public Account getSourceAccount() {
        return sourceAccount;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getTargetAmount() {
        return targetAmount;
    }

    public BigDecimal getCurrentAmount() {
        return currentAmount;
    }

    public LocalDate getTargetDate() {
        return targetDate;
    }

    public SavingsGoalStatus getStatus() {
        return status;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void addContribution(BigDecimal amount) {
        this.currentAmount = this.currentAmount.add(amount).setScale(2, RoundingMode.HALF_EVEN);
        if (this.currentAmount.compareTo(this.targetAmount) >= 0) {
            this.status = SavingsGoalStatus.COMPLETED;
            this.completedAt = Instant.now();
        }
    }

    public void markReleasedAndCancelled() {
        this.currentAmount = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);
        this.status = SavingsGoalStatus.CANCELLED;
        this.completedAt = Instant.now();
    }
}
