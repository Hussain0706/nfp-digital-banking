package com.meridian.bank.transaction.service;

import com.meridian.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

@Component
public class TransactionReferenceGenerator {

    private static final String ALPHANUM = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.BASIC_ISO_DATE;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final TransactionRepository transactionRepository;

    public TransactionReferenceGenerator(TransactionRepository transactionRepository) {
        this.transactionRepository = transactionRepository;
    }

    // Generates TXN-yyyyMMdd- followed by 10 random uppercase alphanumeric characters.
    public String generateUnique() {
        String datePart = LocalDate.now(ZoneOffset.UTC).format(DATE_FMT);
        for (int attempt = 0; attempt < 20; attempt++) {
            StringBuilder suffix = new StringBuilder(10);
            for (int i = 0; i < 10; i++) {
                suffix.append(ALPHANUM.charAt(SECURE_RANDOM.nextInt(ALPHANUM.length())));
            }
            String candidate = "TXN-" + datePart + "-" + suffix;
            if (transactionRepository.findByReference(candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to generate unique transaction reference");
    }
}
