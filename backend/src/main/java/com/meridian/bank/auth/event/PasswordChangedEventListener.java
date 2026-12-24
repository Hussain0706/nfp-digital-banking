package com.meridian.bank.auth.event;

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
public class PasswordChangedEventListener {

    private static final Logger log = LoggerFactory.getLogger(PasswordChangedEventListener.class);

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final JavaMailSender mailSender;
    private final String fromAddress;

    public PasswordChangedEventListener(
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
    public void onPasswordChanged(PasswordChangedEvent event) {
        User user = userRepository.findById(event.userId()).orElse(null);
        if (user != null) {
            notificationRepository.save(new Notification(
                    user,
                    "SECURITY_ALERT",
                    event.actionLabel(),
                    "Your account " + event.actionLabel().toLowerCase() + ". Active sessions were revoked."
            ));
        }

        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            mail.setFrom(fromAddress);
            mail.setTo(event.recipientEmail());
            mail.setSubject("NFP: Security confirmation (" + event.actionLabel() + ")");
            mail.setText("""
                    Dear %s,

                    This is a confirmation that your NFP %s was completed.
                    For your protection, existing refresh sessions have been revoked.

                    NFP
                    Simulated banking application. No real money.
                    """.formatted(event.firstName(), event.actionLabel().toLowerCase()));
            mailSender.send(mail);
        } catch (MailException ex) {
            log.warn("Failed to deliver security email: {}", ex.getMessage());
        }
    }
}
