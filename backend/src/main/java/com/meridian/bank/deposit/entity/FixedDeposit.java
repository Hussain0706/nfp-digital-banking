package com.meridian.bank.deposit.entity;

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
@Table(name = "fixed_deposits")
public class FixedDeposit extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String publicId;

    @Column(name = "deposit_number", nullable = false, unique = true, updatable = false, length = 24)
    private String depositNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_account_id", nullable = false, updatable = false)
    private Account sourceAccount;

    @Column(name = "principal_amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal principalAmount;

    @Column(name = "interest_rate", nullable = false, updatable = false, precision = 5, scale = 2)
    private BigDecimal interestRate;

    @Column(name = "tenure_months", nullable = false, updatable = false)
    private int tenureMonths;

    @Column(name = "accrued_interest", nullable = false, precision = 19, scale = 2)
    private BigDecimal accruedInterest = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_EVEN);

    @Column(name = "last_accrued_date")
    private LocalDate lastAccruedDate;

    @Column(name = "maturity_amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal maturityAmount;

    @Column(name = "maturity_date", nullable = false, updatable = false)
    private LocalDate maturityDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private FixedDepositStatus status = FixedDepositStatus.ACTIVE;

    @Column(name = "auto_payout", nullable = false)
    private boolean autoPayout = true;

    @Column(name = "booking_tx_reference", nullable = false, updatable = false, length = 32)
    private String bookingTxReference;

    @Column(name = "payout_tx_reference", length = 32)
    private String payoutTxReference;

    @Column(name = "closed_at")
    private Instant closedAt;

    protected FixedDeposit() {
    }

    public FixedDeposit(
            String depositNumber,
            User user,
            Account sourceAccount,
            BigDecimal principalAmount,
            BigDecimal interestRate,
            int tenureMonths,
            BigDecimal maturityAmount,
            LocalDate maturityDate,
            String bookingTxReference) {
        this.depositNumber = depositNumber;
        this.user = user;
        this.sourceAccount = sourceAccount;
        this.principalAmount = principalAmount.setScale(2, RoundingMode.HALF_EVEN);
        this.interestRate = interestRate.setScale(2, RoundingMode.HALF_EVEN);
        this.tenureMonths = tenureMonths;
        this.maturityAmount = maturityAmount.setScale(2, RoundingMode.HALF_EVEN);
        this.maturityDate = maturityDate;
        this.bookingTxReference = bookingTxReference;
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

    public String getDepositNumber() {
        return depositNumber;
    }

    public User getUser() {
        return user;
    }

    public Account getSourceAccount() {
        return sourceAccount;
    }

    public BigDecimal getPrincipalAmount() {
        return principalAmount;
    }

    public BigDecimal getInterestRate() {
        return interestRate;
    }

    public int getTenureMonths() {
        return tenureMonths;
    }

    public BigDecimal getAccruedInterest() {
        return accruedInterest;
    }

    public LocalDate getLastAccruedDate() {
        return lastAccruedDate;
    }

    public BigDecimal getMaturityAmount() {
        return maturityAmount;
    }

    public LocalDate getMaturityDate() {
        return maturityDate;
    }

    public FixedDepositStatus getStatus() {
        return status;
    }

    public boolean isAutoPayout() {
        return autoPayout;
    }

    public String getBookingTxReference() {
        return bookingTxReference;
    }

    public String getPayoutTxReference() {
        return payoutTxReference;
    }

    public Instant getClosedAt() {
        return closedAt;
    }

    public void addDailyAccrual(BigDecimal dailyInterest, LocalDate accruedDate) {
        BigDecimal maxInterest = this.maturityAmount.subtract(this.principalAmount);
        BigDecimal next = this.accruedInterest.add(dailyInterest).setScale(2, RoundingMode.HALF_EVEN);
        this.accruedInterest = next.compareTo(maxInterest) > 0 ? maxInterest : next;
        this.lastAccruedDate = accruedDate;
    }

    public void markSettled(FixedDepositStatus finalStatus, BigDecimal finalInterest, String payoutTxRef) {
        this.status = finalStatus;
        this.accruedInterest = finalInterest.setScale(2, RoundingMode.HALF_EVEN);
        this.payoutTxReference = payoutTxRef;
        this.closedAt = Instant.now();
    }
}
