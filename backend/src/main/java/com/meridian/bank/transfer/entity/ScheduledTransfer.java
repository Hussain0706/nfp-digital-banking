package com.meridian.bank.transfer.entity;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.beneficiary.entity.Beneficiary;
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
@Table(name = "scheduled_transfers")
public class ScheduledTransfer extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_account_id", nullable = false)
    private Account fromAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "beneficiary_id", nullable = false)
    private Beneficiary beneficiary;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "frequency", nullable = false, length = 24)
    private ScheduledFrequency frequency;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private ScheduledTransferStatus status = ScheduledTransferStatus.ACTIVE;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "category", length = 64)
    private String category;

    @Column(name = "next_run_at", nullable = false)
    private Instant nextRunAt;

    @Column(name = "last_run_at")
    private Instant lastRunAt;

    @Column(name = "last_transaction_reference", length = 32)
    private String lastTransactionReference;

    @Column(name = "retry_count", nullable = false)
    private int retryCount = 0;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "end_date")
    private LocalDate endDate;

    protected ScheduledTransfer() {
    }

    public ScheduledTransfer(
            User user,
            Account fromAccount,
            Beneficiary beneficiary,
            BigDecimal amount,
            ScheduledFrequency frequency,
            String description,
            String category,
            Instant nextRunAt,
            LocalDate endDate) {
        this.user = user;
        this.fromAccount = fromAccount;
        this.beneficiary = beneficiary;
        this.amount = amount.setScale(2, RoundingMode.HALF_EVEN);
        this.frequency = frequency;
        this.description = description;
        this.category = category;
        this.nextRunAt = nextRunAt;
        this.endDate = endDate;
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

    public Account getFromAccount() {
        return fromAccount;
    }

    public Beneficiary getBeneficiary() {
        return beneficiary;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public ScheduledFrequency getFrequency() {
        return frequency;
    }

    public ScheduledTransferStatus getStatus() {
        return status;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public Instant getNextRunAt() {
        return nextRunAt;
    }

    public Instant getLastRunAt() {
        return lastRunAt;
    }

    public String getLastTransactionReference() {
        return lastTransactionReference;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public String getLastError() {
        return lastError;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void claimLeaseUntil(Instant leaseUntil) {
        this.nextRunAt = leaseUntil;
    }

    public void pause() {
        this.status = ScheduledTransferStatus.PAUSED;
    }

    public void resume(Instant nextRunAt) {
        this.status = ScheduledTransferStatus.ACTIVE;
        this.nextRunAt = nextRunAt;
        this.retryCount = 0;
        this.lastError = null;
    }

    public void cancel() {
        this.status = ScheduledTransferStatus.CANCELLED;
    }

    public void recordSuccess(Instant executedAt, String txReference, Instant nextRunOrNull) {
        this.lastRunAt = executedAt;
        this.lastTransactionReference = txReference;
        this.retryCount = 0;
        this.lastError = null;
        if (nextRunOrNull == null) {
            this.status = ScheduledTransferStatus.COMPLETED;
        } else {
            this.nextRunAt = nextRunOrNull;
            this.status = ScheduledTransferStatus.ACTIVE;
        }
    }

    public void recordFailureAndRetry(Instant attemptedAt, String error, Instant retryAt) {
        this.lastRunAt = attemptedAt;
        this.retryCount += 1;
        this.lastError = truncate(error, 500);
        this.nextRunAt = retryAt;
        this.status = ScheduledTransferStatus.ACTIVE;
    }

    public void markFailed(Instant attemptedAt, String error) {
        this.lastRunAt = attemptedAt;
        this.retryCount += 1;
        this.lastError = truncate(error, 500);
        this.status = ScheduledTransferStatus.FAILED;
    }

    private static String truncate(String raw, int max) {
        if (raw == null) return null;
        return raw.length() <= max ? raw : raw.substring(0, max);
    }
}
