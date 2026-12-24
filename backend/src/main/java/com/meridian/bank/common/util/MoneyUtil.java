package com.meridian.bank.common.util;

import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class MoneyUtil {

    private MoneyUtil() {
    }

    public static BigDecimal parsePositiveAmount(String rawAmount) {
        if (rawAmount == null || rawAmount.isBlank()) {
            throw new BankException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_AMOUNT, "Amount is required.");
        }
        final BigDecimal parsed;
        try {
            parsed = new BigDecimal(rawAmount.trim());
        } catch (NumberFormatException ex) {
            throw new BankException(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_AMOUNT, "Provide a valid decimal amount.");
        }
        if (parsed.scale() > 2) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_AMOUNT,
                    "Amount cannot have more than two decimal places."
            );
        }
        if (parsed.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.INVALID_AMOUNT,
                    "Amount must be greater than zero."
            );
        }
        return parsed.setScale(2, RoundingMode.HALF_EVEN);
    }

    public static BigDecimal scale(BigDecimal amount) {
        return (amount != null ? amount : BigDecimal.ZERO).setScale(2, RoundingMode.HALF_EVEN);
    }

    public static String format(BigDecimal amount) {
        return scale(amount).toPlainString();
    }
}
