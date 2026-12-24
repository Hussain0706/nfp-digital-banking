package com.meridian.bank.transaction.entity;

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
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "transactions")
public class Transaction extends BaseEntity {

    private static final Map<TransactionStatus, Set<TransactionStatus>> ALLOWED_TRANSITIONS =
            new EnumMap<>(TransactionStatus.class);

    static {
        ALLOWED_TRANSITIONS.put(TransactionStatus.PENDING, EnumSet.of(TransactionStatus.COMPLETED, TransactionStatus.FAILED));
        ALLOWED_TRANSITIONS.put(TransactionStatus.SCHEDULED, EnumSet.of(TransactionStatus.PENDING, TransactionStatus.COMPLETED, TransactionStatus.FAILED));
        ALLOWED_TRANSITIONS.put(TransactionStatus.COMPLETED, EnumSet.of(TransactionStatus.REVERSED));
        ALLOWED_TRANSITIONS.put(TransactionStatus.FAILED, EnumSet.noneOf(TransactionStatus.class));
        ALLOWED_TRANSITIONS.put(TransactionStatus.REVERSED, EnumSet.noneOf(TransactionStatus.class));
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String publicId;

    @Column(name = "reference", nullable = false, unique = true, length = 32)
    private String reference;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_account_id", nullable = false)
    private Account fromAccount;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_account_id", nullable = false)
    private Account toAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "initiated_by")
    private User initiatedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "transaction_type", nullable = false, length = 32)
    private TransactionType transactionType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private TransactionStatus status = TransactionStatus.PENDING;

    @Column(name = "amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "description", length = 255)
    private String description;

    @Column(name = "category", length = 64)
    private String category;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected Transaction() {
    }

    public Transaction(
            String reference,
            Account fromAccount,
            Account toAccount,
            User initiatedBy,
            TransactionType transactionType,
            BigDecimal amount,
            String description) {
        this.reference = reference;
        this.fromAccount = fromAccount;
        this.toAccount = toAccount;
        this.initiatedBy = initiatedBy;
        this.transactionType = transactionType;
        this.amount = amount.setScale(2, RoundingMode.HALF_EVEN);
        this.description = description;
    }

    @PrePersist
    void ensurePublicId() {
        if (this.publicId == null) {
            this.publicId = UUID.randomUUID().toString();
        }
    }

    // Enforces the transaction state machine so terminal states cannot move backward.
    public void transitionTo(TransactionStatus nextStatus) {
        Set<TransactionStatus> allowed = ALLOWED_TRANSITIONS.getOrDefault(this.status, EnumSet.noneOf(TransactionStatus.class));
        if (!allowed.contains(nextStatus)) {
            throw new IllegalStateException("Illegal transaction status transition from " + this.status + " to " + nextStatus);
        }
        this.status = nextStatus;
        if (nextStatus == TransactionStatus.COMPLETED) {
            this.completedAt = Instant.now();
        }
    }

    public void markFailed(String failureCode, String failureReason) {
        transitionTo(TransactionStatus.FAILED);
        this.failureCode = failureCode;
        this.failureReason = failureReason;
    }

    public Long getId() {
        return id;
    }

    public String getPublicId() {
        return publicId;
    }

    public String getReference() {
        return reference;
    }

    public Account getFromAccount() {
        return fromAccount;
    }

    public Account getToAccount() {
        return toAccount;
    }

    public User getInitiatedBy() {
        return initiatedBy;
    }

    public TransactionType getTransactionType() {
        return transactionType;
    }

    public TransactionStatus getStatus() {
        return status;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }
}
