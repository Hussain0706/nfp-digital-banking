package com.meridian.bank;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.entity.SystemAccountCode;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.admin.repository.SystemSettingRepository;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@ActiveProfiles("test")
class SchemaAndSystemAccountsRepositoryTest {

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private SystemSettingRepository systemSettingRepository;

    @Autowired
    private UserRepository userRepository;

    // Proves V2 seeded all three RBAC roles into MySQL.
    @Test
    void seededRolesExist() {
        assertThat(roleRepository.findByName(RoleName.CUSTOMER)).isPresent();
        assertThat(roleRepository.findByName(RoleName.EMPLOYEE)).isPresent();
        assertThat(roleRepository.findByName(RoleName.ADMIN)).isPresent();
    }

    // Proves V2 seeded the three SYSTEM clearing accounts required for double-entry ledger balance.
    @Test
    void seededSystemAccountsExist() {
        assertThat(accountRepository.findBySystemAccountCode(SystemAccountCode.CASH_SETTLEMENT))
                .isPresent()
                .get()
                .extracting(Account::getAccountType)
                .isEqualTo(AccountType.SYSTEM);
        assertThat(accountRepository.findBySystemAccountCode(SystemAccountCode.FEE_INCOME)).isPresent();
        assertThat(accountRepository.findBySystemAccountCode(SystemAccountCode.INTEREST_EXPENSE)).isPresent();
    }

    // Proves V2 seeded default banking limits and rules in system_settings.
    @Test
    void seededSystemSettingsExist() {
        assertThat(systemSettingRepository.findBySettingKey("DEFAULT_MINIMUM_BALANCE"))
                .isPresent()
                .get()
                .extracting(s -> s.getSettingValue())
                .isEqualTo("1000.00");
        assertThat(systemSettingRepository.findBySettingKey("BENEFICIARY_COOLING_MINUTES")).isPresent();
    }

    // Proves the MySQL CHECK constraint blocks negative balances on customer SAVINGS accounts.
    @Test
    void negativeSavingsBalanceIsRejectedByDatabaseCheckConstraint() {
        User user = userRepository.saveAndFlush(new User("checktest@example.com", "$2a$12$dummyhashvalue1234567890123456789012345678901234"));
        Account savings = new Account(user, "000199999991", "MTBK0000001", AccountType.SAVINGS, new BigDecimal("1000.00"));
        savings.setBalance(new BigDecimal("-1.00"));

        assertThatThrownBy(() -> accountRepository.saveAndFlush(savings))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
