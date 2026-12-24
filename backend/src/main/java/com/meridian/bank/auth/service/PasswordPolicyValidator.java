package com.meridian.bank.auth.service;

import com.meridian.bank.common.exception.BankException;
import com.meridian.bank.common.exception.ErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Set;

@Component
public class PasswordPolicyValidator {

    private static final Set<String> COMMON_PASSWORDS = Set.of(
            "password1234",
            "password@123",
            "123456789012",
            "qwerty123456",
            "welcome@1234",
            "admin@123456",
            "meridian1234",
            "letmein12345"
    );

    public void validate(String password, String email) {
        if (password == null || password.length() < 12 || password.length() > 128) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.PASSWORD_POLICY_VIOLATION,
                    "Password must be between 12 and 128 characters."
            );
        }

        boolean hasUpper = password.chars().anyMatch(Character::isUpperCase);
        boolean hasLower = password.chars().anyMatch(Character::isLowerCase);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        boolean hasSpecial = password.chars().anyMatch(ch -> !Character.isLetterOrDigit(ch));

        if (!hasUpper || !hasLower || !hasDigit || !hasSpecial) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.PASSWORD_POLICY_VIOLATION,
                    "Password must include uppercase, lowercase, a digit, and a special character."
            );
        }

        String lower = password.toLowerCase(Locale.ROOT);
        if (COMMON_PASSWORDS.contains(lower)) {
            throw new BankException(
                    HttpStatus.BAD_REQUEST,
                    ErrorCode.PASSWORD_POLICY_VIOLATION,
                    "This password is too common. Choose a stronger passphrase."
            );
        }

        if (email != null && email.contains("@")) {
            String localPart = email.substring(0, email.indexOf('@')).toLowerCase(Locale.ROOT);
            if (localPart.length() >= 4 && lower.contains(localPart)) {
                throw new BankException(
                        HttpStatus.BAD_REQUEST,
                        ErrorCode.PASSWORD_POLICY_VIOLATION,
                        "Password cannot contain your email username."
                );
            }
        }
    }
}
