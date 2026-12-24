package com.meridian.bank.account;

import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.account.service.AccountNumberGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountNumberGeneratorTest {

    @Mock
    private AccountRepository accountRepository;

    // Proves every generated account number is 12 digits, starts with branch 0001, and passes Luhn check digit.
    @Test
    void generatesValidTwelveDigitLuhnAccountNumber() {
        when(accountRepository.findByAccountNumber(anyString())).thenReturn(Optional.empty());
        AccountNumberGenerator generator = new AccountNumberGenerator(accountRepository);

        for (int i = 0; i < 20; i++) {
            String accountNumber = generator.generateUnique();
            assertThat(accountNumber).hasSize(12).startsWith("0001");
            assertThat(AccountNumberGenerator.isValidLuhn12(accountNumber)).isTrue();
        }
    }
}
