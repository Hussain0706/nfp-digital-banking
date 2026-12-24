package com.meridian.bank.auth;

import com.meridian.bank.auth.service.PasswordPolicyValidator;
import com.meridian.bank.common.exception.BankException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyValidatorTest {

    private final PasswordPolicyValidator validator = new PasswordPolicyValidator();

    // Proves a 12+ char passphrase with mixed case, digit, and symbol passes policy.
    @Test
    void acceptsStrongPassword() {
        assertThatCode(() -> validator.validate("Meridian!2026Bank", "aarav@example.com"))
                .doesNotThrowAnyException();
    }

    // Proves common weak passwords are rejected even when they satisfy length/character rules.
    @Test
    void rejectsCommonPassword() {
        assertThatThrownBy(() -> validator.validate("Welcome@1234", "aarav@example.com"))
                .isInstanceOf(BankException.class);
    }

    // Proves passwords containing the customer's email username are rejected.
    @Test
    void rejectsPasswordContainingEmailUsername() {
        assertThatThrownBy(() -> validator.validate("Aarav!2026Secure", "aarav@example.com"))
                .isInstanceOf(BankException.class);
    }
}
