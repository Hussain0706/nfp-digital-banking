package com.meridian.bank.transfer.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class ScheduledTransferScheduler {

    private static final Logger log = LoggerFactory.getLogger(ScheduledTransferScheduler.class);

    private final ScheduledTransferService scheduledTransferService;

    public ScheduledTransferScheduler(ScheduledTransferService scheduledTransferService) {
        this.scheduledTransferService = scheduledTransferService;
    }

    @Scheduled(fixedDelayString = "${app.scheduler.scheduled-transfer-interval-ms:60000}")
    public void runDueTransfers() {
        int count = scheduledTransferService.processDueTransfers();
        if (count > 0) {
            log.info("Processed {} due scheduled transfer(s).", count);
        }
    }
}
