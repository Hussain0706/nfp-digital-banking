package com.meridian.bank.transaction;

import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.util.MoneyUtil;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyUtilTest {

    // Proves valid positive INR strings parse to BigDecimal with scale 2.
    @Test
    void parsesValidAmount() {
        assertThat(MoneyUtil.parsePositiveAmount("5000.00")).isEqualByComparingTo(new BigDecimal("5000.00"));
        assertThat(MoneyUtil.parsePositiveAmount("100")).isEqualByComparingTo(new BigDecimal("100.00"));
    }

    // Proves zero, negative, and three-decimal amounts are rejected.
    @Test
    void rejectsZeroNegativeAndThreeDecimalAmounts() {
        assertThatThrownBy(() -> MoneyUtil.parsePositiveAmount("0.00")).isInstanceOf(BankException.class);
        assertThatThrownBy(() -> MoneyUtil.parsePositiveAmount("-50.00")).isInstanceOf(BankException.class);
        assertThatThrownBy(() -> MoneyUtil.parsePositiveAmount("10.123")).isInstanceOf(BankException.class);
    }
}
