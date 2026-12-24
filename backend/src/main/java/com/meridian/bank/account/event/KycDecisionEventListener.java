package com.meridian.bank.account.event;

import com.meridian.bank.account.entity.KycReviewStatus;
import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.repository.NotificationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class KycDecisionEventListener {

    private static final Logger log = LoggerFactory.getLogger(KycDecisionEventListener.class);

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final JavaMailSender mailSender;
    private final String fromAddress;

    public KycDecisionEventListener(
            NotificationRepository notificationRepository,
            UserRepository userRepository,
            JavaMailSender mailSender,
            @Value("${app.mail.from:no-reply@meridianbank.example.com}") String fromAddress) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Async("bankAsyncExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onKycDecision(KycDecisionEvent event) {
        boolean approved = event.decision() == KycReviewStatus.APPROVED;
        String title = approved ? "KYC verification approved" : "KYC verification requires attention";
        String message = approved
                ? "Your identity documents were verified and your savings account is now active."
                : "Your KYC submission was rejected: " + event.reason();

        User customer = userRepository.findById(event.customerUserId()).orElse(null);
        if (customer != null) {
            notificationRepository.save(new Notification(customer, "KYC_DECISION", title, message));
        }

        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            mail.setFrom(fromAddress);
            mail.setTo(event.customerEmail());
            mail.setSubject("NFP: " + title);
            mail.setText("""
                    Dear %s,

                    %s

                    NFP
                    Simulated banking application. No real money.
                    """.formatted(event.firstName(), message));
            mailSender.send(mail);
        } catch (MailException ex) {
            log.warn("Failed to send KYC decision email: {}", ex.getMessage());
        }
    }
}
