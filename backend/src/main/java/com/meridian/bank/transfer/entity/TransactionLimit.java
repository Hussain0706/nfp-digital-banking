package com.meridian.bank.transfer.entity;

import com.meridian.bank.auth.entity.User;
import com.meridian.bank.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Entity
@Table(name = "transaction_limits")
public class TransactionLimit extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", unique = true)
    private User user;

    @Column(name = "per_transfer_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal perTransferLimit;

    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyLimit;

    @Column(name = "monthly_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal monthlyLimit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private User updatedBy;

    protected TransactionLimit() {
    }

    public TransactionLimit(
            User user,
            BigDecimal perTransferLimit,
            BigDecimal dailyLimit,
            BigDecimal monthlyLimit,
            User updatedBy) {
        this.user = user;
        this.perTransferLimit = perTransferLimit.setScale(2, RoundingMode.HALF_EVEN);
        this.dailyLimit = dailyLimit.setScale(2, RoundingMode.HALF_EVEN);
        this.monthlyLimit = monthlyLimit.setScale(2, RoundingMode.HALF_EVEN);
        this.updatedBy = updatedBy;
    }

    public Long getId() {
        return id;
    }

    public User getUser() {
        return user;
    }

    public BigDecimal getPerTransferLimit() {
        return perTransferLimit;
    }

    public void setPerTransferLimit(BigDecimal perTransferLimit) {
        this.perTransferLimit = perTransferLimit.setScale(2, RoundingMode.HALF_EVEN);
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public void setDailyLimit(BigDecimal dailyLimit) {
        this.dailyLimit = dailyLimit.setScale(2, RoundingMode.HALF_EVEN);
    }

    public BigDecimal getMonthlyLimit() {
        return monthlyLimit;
    }

    public void setMonthlyLimit(BigDecimal monthlyLimit) {
        this.monthlyLimit = monthlyLimit.setScale(2, RoundingMode.HALF_EVEN);
    }

    public User getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(User updatedBy) {
        this.updatedBy = updatedBy;
    }
}
