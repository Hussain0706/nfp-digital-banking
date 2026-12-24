package com.meridian.bank.card.entity;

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
import java.util.UUID;

@Entity
@Table(name = "virtual_cards")
public class VirtualCard extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, updatable = false, length = 36, columnDefinition = "CHAR(36)")
    private String publicId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    private Account account;

    @Column(name = "card_label", nullable = false, length = 80)
    private String cardLabel;

    @Column(name = "card_number_masked", nullable = false, updatable = false, length = 24)
    private String cardNumberMasked;

    @Column(name = "last_four", nullable = false, updatable = false, length = 4, columnDefinition = "CHAR(4)")
    private String lastFour;

    @Column(name = "expiry_month", nullable = false, updatable = false)
    private int expiryMonth;

    @Column(name = "expiry_year", nullable = false, updatable = false)
    private int expiryYear;

    @Column(name = "network", nullable = false, updatable = false, length = 16)
    private String network = "VISA";

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private CardStatus status = CardStatus.ACTIVE;

    @Column(name = "daily_limit", nullable = false, precision = 19, scale = 2)
    private BigDecimal dailyLimit = new BigDecimal("25000.00");

    @Column(name = "online_payments_enabled", nullable = false)
    private boolean onlinePaymentsEnabled = true;

    @Column(name = "contactless_enabled", nullable = false)
    private boolean contactlessEnabled = true;

    @Column(name = "international_enabled", nullable = false)
    private boolean internationalEnabled = false;

    protected VirtualCard() {
    }

    public VirtualCard(
            User user,
            Account account,
            String cardLabel,
            String cardNumberMasked,
            String lastFour,
            int expiryMonth,
            int expiryYear,
            BigDecimal dailyLimit) {
        this.user = user;
        this.account = account;
        this.cardLabel = cardLabel;
        this.cardNumberMasked = cardNumberMasked;
        this.lastFour = lastFour;
        this.expiryMonth = expiryMonth;
        this.expiryYear = expiryYear;
        this.dailyLimit = dailyLimit.setScale(2, RoundingMode.HALF_EVEN);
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

    public Account getAccount() {
        return account;
    }

    public String getCardLabel() {
        return cardLabel;
    }

    public String getCardNumberMasked() {
        return cardNumberMasked;
    }

    public String getLastFour() {
        return lastFour;
    }

    public int getExpiryMonth() {
        return expiryMonth;
    }

    public int getExpiryYear() {
        return expiryYear;
    }

    public String getNetwork() {
        return network;
    }

    public CardStatus getStatus() {
        return status;
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public boolean isOnlinePaymentsEnabled() {
        return onlinePaymentsEnabled;
    }

    public boolean isContactlessEnabled() {
        return contactlessEnabled;
    }

    public boolean isInternationalEnabled() {
        return internationalEnabled;
    }

    public void updateControls(
            CardStatus status,
            BigDecimal dailyLimit,
            Boolean onlinePaymentsEnabled,
            Boolean contactlessEnabled,
            Boolean internationalEnabled) {
        if (status != null) {
            this.status = status;
        }
        if (dailyLimit != null) {
            this.dailyLimit = dailyLimit.setScale(2, RoundingMode.HALF_EVEN);
        }
        if (onlinePaymentsEnabled != null) {
            this.onlinePaymentsEnabled = onlinePaymentsEnabled;
        }
        if (contactlessEnabled != null) {
            this.contactlessEnabled = contactlessEnabled;
        }
        if (internationalEnabled != null) {
            this.internationalEnabled = internationalEnabled;
        }
    }
}
