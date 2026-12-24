package com.meridian.bank.account.service;

import com.meridian.bank.account.repository.AccountRepository;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;

@Component
public class AccountNumberGenerator {

    private static final String BRANCH_PREFIX = "0001";
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AccountRepository accountRepository;

    public AccountNumberGenerator(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    // Generates a unique 12-digit number: 4-digit branch code + 7 random digits + 1 Luhn check digit.
    public String generateUnique() {
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder body = new StringBuilder(BRANCH_PREFIX);
            for (int i = 0; i < 7; i++) {
                body.append(SECURE_RANDOM.nextInt(10));
            }
            int checkDigit = computeLuhnCheckDigit(body.toString());
            String candidate = body.append(checkDigit).toString();
            if (accountRepository.findByAccountNumber(candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate a unique account number");
    }

    public static int computeLuhnCheckDigit(String firstElevenDigits) {
        int sum = 0;
        boolean doubleDigit = true;
        for (int i = firstElevenDigits.length() - 1; i >= 0; i--) {
            int digit = Character.getNumericValue(firstElevenDigits.charAt(i));
            if (doubleDigit) {
                digit *= 2;
                if (digit > 9) {
                    digit -= 9;
                }
            }
            sum += digit;
            doubleDigit = !doubleDigit;
        }
        return (10 - (sum % 10)) % 10;
    }

    public static boolean isValidLuhn12(String accountNumber) {
        if (accountNumber == null || !accountNumber.matches("^\\d{12}$")) {
            return false;
        }
        int expected = computeLuhnCheckDigit(accountNumber.substring(0, 11));
        int actual = Character.getNumericValue(accountNumber.charAt(11));
        return expected == actual;
    }
}
