package com.meridian.bank.deposit.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class FixedDepositScheduler {

    private static final Logger log = LoggerFactory.getLogger(FixedDepositScheduler.class);

    private final FixedDepositService fixedDepositService;

    public FixedDepositScheduler(FixedDepositService fixedDepositService) {
        this.fixedDepositService = fixedDepositService;
    }

    @Scheduled(cron = "0 5 0 * * *", zone = "Asia/Kolkata")
    public void runDailyAccrualAndMaturities() {
        int count = fixedDepositService.runInterestAccrual();
        if (count > 0) {
            log.info("Ran daily fixed deposit interest accrual on {} active deposit(s).", count);
        }
    }
}
