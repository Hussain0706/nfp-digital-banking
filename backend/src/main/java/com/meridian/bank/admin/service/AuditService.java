package com.meridian.bank.admin.service;

import com.meridian.bank.admin.entity.AuditLog;
import com.meridian.bank.admin.entity.AuditOutcome;
import com.meridian.bank.admin.repository.AuditLogRepository;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.common.filter.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;

    public AuditService(AuditLogRepository auditLogRepository, UserRepository userRepository) {
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
    }

    // REQUIRES_NEW guarantees failed security events persist even when the outer transaction rolls back.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(
            Long actorUserId,
            String action,
            String entityType,
            String entityId,
            String ipAddress,
            AuditOutcome outcome,
            String reason,
            String details) {
        User actor = actorUserId != null ? userRepository.findById(actorUserId).orElse(null) : null;
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        AuditLog entry = new AuditLog(
                actor,
                action,
                entityType,
                entityId,
                ipAddress,
                correlationId,
                outcome,
                reason,
                details
        );
        auditLogRepository.save(entry);
    }
}
