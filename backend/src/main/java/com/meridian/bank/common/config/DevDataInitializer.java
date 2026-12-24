package com.meridian.bank.common.config;

import com.meridian.bank.account.entity.Account;
import com.meridian.bank.account.entity.AccountStatus;
import com.meridian.bank.account.entity.AccountStatusHistory;
import com.meridian.bank.account.entity.AccountType;
import com.meridian.bank.account.entity.SystemAccountCode;
import com.meridian.bank.account.repository.AccountRepository;
import com.meridian.bank.account.repository.AccountStatusHistoryRepository;
import com.meridian.bank.account.service.AccountNumberGenerator;
import com.meridian.bank.auth.entity.CustomerProfile;
import com.meridian.bank.auth.entity.KycStatus;
import com.meridian.bank.auth.entity.Role;
import com.meridian.bank.auth.entity.RoleName;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.entity.UserStatus;
import com.meridian.bank.auth.repository.CustomerProfileRepository;
import com.meridian.bank.auth.repository.RoleRepository;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.transaction.entity.TransactionType;
import com.meridian.bank.transaction.service.LedgerPostingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;

@Component
@Profile({"dev", "demo"})
public class DevDataInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DevDataInitializer.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final CustomerProfileRepository profileRepository;
    private final AccountRepository accountRepository;
    private final AccountStatusHistoryRepository historyRepository;
    private final AccountNumberGenerator accountNumberGenerator;
    private final PasswordEncoder passwordEncoder;
    private final LedgerPostingService ledgerPostingService;

    public DevDataInitializer(
            UserRepository userRepository,
            RoleRepository roleRepository,
            CustomerProfileRepository profileRepository,
            AccountRepository accountRepository,
            AccountStatusHistoryRepository historyRepository,
            AccountNumberGenerator accountNumberGenerator,
            PasswordEncoder passwordEncoder,
            LedgerPostingService ledgerPostingService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.profileRepository = profileRepository;
        this.accountRepository = accountRepository;
        this.historyRepository = historyRepository;
        this.accountNumberGenerator = accountNumberGenerator;
        this.passwordEncoder = passwordEncoder;
        this.ledgerPostingService = ledgerPostingService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        seedUser(
                "customer@meridianbank.example.com",
                "Customer!2026Bank",
                "Aarav",
                "Sharma",
                "+919800000000",
                RoleName.CUSTOMER,
                true,
                BigDecimal.ZERO
        );
        seedUser(
                "employee@meridianbank.example.com",
                "Employee!2026Bank",
                "Kavya",
                "Reddy",
                "+919800000001",
                RoleName.EMPLOYEE,
                false,
                BigDecimal.ZERO
        );
        seedUser(
                "admin@meridianbank.example.com",
                "Admin!2026Bank",
                "Vikram",
                "Mehta",
                "+919800000002",
                RoleName.ADMIN,
                false,
                BigDecimal.ZERO
        );

        String[][] extraCustomers = {
                {"priya.nair@nfpbank.example.com", "Priya", "Nair", "+919800000011"},
                {"rohan.kulkarni@nfpbank.example.com", "Rohan", "Kulkarni", "+919800000012"},
                {"ananya.iyer@nfpbank.example.com", "Ananya", "Iyer", "+919800000013"},
                {"kabir.verma@nfpbank.example.com", "Kabir", "Verma", "+919800000014"},
                {"meera.krishnan@nfpbank.example.com", "Meera", "Krishnan", "+919800000015"},
                {"siddharth.joshi@nfpbank.example.com", "Siddharth", "Joshi", "+919800000016"},
                {"divya.menon@nfpbank.example.com", "Divya", "Menon", "+919800000017"},
                {"arjun.deshmukh@nfpbank.example.com", "Arjun", "Deshmukh", "+919800000018"},
                {"neha.kapoor@nfpbank.example.com", "Neha", "Kapoor", "+919800000019"},
                {"karan.malhotra@nfpbank.example.com", "Karan", "Malhotra", "+919800000020"}
        };
        BigDecimal openingDemoDeposit = new BigDecimal("25000.00");
        for (String[] c : extraCustomers) {
            seedUser(c[0], "Customer!2026Bank", c[1], c[2], c[3], RoleName.CUSTOMER, true, openingDemoDeposit);
        }
    }

    private void seedUser(
            String email,
            String rawPassword,
            String firstName,
            String lastName,
            String phone,
            RoleName roleName,
            boolean openActiveSavingsAccount,
            BigDecimal initialDeposit) {
        if (userRepository.existsByEmailIgnoreCase(email)) {
            return;
        }
        Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> new IllegalStateException("Role not seeded: " + roleName));
        User user = new User(email, passwordEncoder.encode(rawPassword));
        user.setStatus(UserStatus.ACTIVE);
        user.addRole(role);
        user = userRepository.save(user);

        CustomerProfile profile = new CustomerProfile(user, firstName, lastName, phone);
        if (openActiveSavingsAccount) {
            profile.setKycStatus(KycStatus.APPROVED);
            profile.setPinHash(passwordEncoder.encode("4829"));
        }
        profileRepository.save(profile);

        if (openActiveSavingsAccount) {
            Account account = new Account(
                    user,
                    accountNumberGenerator.generateUnique(),
                    "MTBK0000001",
                    AccountType.SAVINGS,
                    new BigDecimal("1000.00")
            );
            account.setStatus(AccountStatus.ACTIVE);
            account.setOpenedAt(Instant.now());
            account = accountRepository.save(account);
            historyRepository.save(new AccountStatusHistory(
                    account,
                    null,
                    AccountStatus.ACTIVE,
                    user,
                    "Demo-only customer savings account initialized for dev"
            ));
            if (initialDeposit != null && initialDeposit.compareTo(BigDecimal.ZERO) > 0) {
                Account cashSettlement = accountRepository.findBySystemAccountCode(SystemAccountCode.CASH_SETTLEMENT)
                        .orElseThrow(() -> new IllegalStateException("System account CASH_SETTLEMENT not seeded"));
                ledgerPostingService.postBalancedMovement(
                        cashSettlement,
                        account,
                        user,
                        TransactionType.DEPOSIT,
                        initialDeposit,
                        "Demo opening deposit",
                        "Cash Desk"
                );
            }
        }
        log.info("Demo-only {} account initialized for local dev: {}", roleName, email);
    }
}
