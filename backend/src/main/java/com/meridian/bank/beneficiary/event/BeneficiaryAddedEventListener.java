package com.meridian.bank.beneficiary.event;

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
public class BeneficiaryAddedEventListener {

    private static final Logger log = LoggerFactory.getLogger(BeneficiaryAddedEventListener.class);

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final JavaMailSender mailSender;
    private final String fromAddress;

    public BeneficiaryAddedEventListener(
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
    public void onBeneficiaryAdded(BeneficiaryAddedEvent event) {
        String title = "New beneficiary added";
        String message = String.format(
                "%s (%s) was added as a beneficiary. Transfers unlock after the %d-minute cooling period.",
                event.beneficiaryName(),
                event.accountNumberMasked(),
                event.coolingMinutes()
        );

        User user = userRepository.findById(event.userId()).orElse(null);
        if (user != null) {
            notificationRepository.save(new Notification(user, "BENEFICIARY_ADDED", title, message));
        }

        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            mail.setFrom(fromAddress);
            mail.setTo(event.email());
            mail.setSubject("NFP: New beneficiary added");
            mail.setText("""
                    Dear %s,

                    %s

                    If you did not add this beneficiary, remove it immediately and change your password.

                    NFP
                    Simulated banking application. No real money.
                    """.formatted(event.firstName(), message));
            mailSender.send(mail);
        } catch (MailException ex) {
            log.warn("Failed to send beneficiary notification email: {}", ex.getMessage());
        }
    }
}
