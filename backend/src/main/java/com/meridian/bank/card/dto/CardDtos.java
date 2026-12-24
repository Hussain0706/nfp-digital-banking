package com.meridian.bank.card.dto;

import com.meridian.bank.card.entity.CardStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class CardDtos {

    private CardDtos() {
    }

    public record IssueCardRequest(
            @NotBlank(message = "Savings account is required.")
            String accountPublicId,

            @NotBlank(message = "Card label is required.")
            @Size(min = 2, max = 80, message = "Card label must be between 2 and 80 characters.")
            String cardLabel,

            @Pattern(regexp = "^(\\d+(\\.\\d{1,2})?)?$", message = "Enter a valid positive daily limit.")
            String dailyLimit
    ) {
    }

    public record UpdateCardControlsRequest(
            CardStatus status,

            @Pattern(regexp = "^(\\d+(\\.\\d{1,2})?)?$", message = "Enter a valid positive daily limit.")
            String dailyLimit,

            Boolean onlinePaymentsEnabled,
            Boolean contactlessEnabled,
            Boolean internationalEnabled
    ) {
    }

    public record CardResponse(
            String publicId,
            String accountPublicId,
            String accountNumberMasked,
            String cardLabel,
            String cardNumberMasked,
            String lastFour,
            int expiryMonth,
            int expiryYear,
            String network,
            CardStatus status,
            String dailyLimit,
            boolean onlinePaymentsEnabled,
            boolean contactlessEnabled,
            boolean internationalEnabled,
            String createdAt
    ) {
    }
}
