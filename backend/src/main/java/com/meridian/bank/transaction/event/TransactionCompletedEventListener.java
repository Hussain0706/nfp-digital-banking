package com.meridian.bank.transaction.event;

import com.meridian.bank.auth.entity.User;
import com.meridian.bank.auth.repository.UserRepository;
import com.meridian.bank.notification.entity.Notification;
import com.meridian.bank.notification.entity.NotificationPreference;
import com.meridian.bank.notification.repository.NotificationPreferenceRepository;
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
public class TransactionCompletedEventListener {

    private static final Logger log = LoggerFactory.getLogger(TransactionCompletedEventListener.class);

    private final NotificationRepository notificationRepository;
    private final NotificationPreferenceRepository preferenceRepository;
    private final UserRepository userRepository;
    private final JavaMailSender mailSender;
    private final String fromAddress;

    public TransactionCompletedEventListener(
            NotificationRepository notificationRepository,
            NotificationPreferenceRepository preferenceRepository,
            UserRepository userRepository,
            JavaMailSender mailSender,
            @Value("${app.mail.from:no-reply@meridianbank.example.com}") String fromAddress) {
        this.notificationRepository = notificationRepository;
        this.preferenceRepository = preferenceRepository;
        this.userRepository = userRepository;
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Async("bankAsyncExecutor")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTransactionCompleted(TransactionCompletedEvent event) {
        String actionLabel = "CREDIT".equals(event.direction()) ? "credited" : "debited";
        String title = event.type().name().replace('_', ' ') + " " + actionLabel;
        String message = String.format(
                "₹%s %s. Reference %s. Updated balance: ₹%s.",
                event.amountFormatted(),
                actionLabel,
                event.reference(),
                event.balanceAfterFormatted()
        );

        NotificationPreference pref = preferenceRepository
                .findByUserIdAndEventType(event.userId(), "TRANSACTION_POSTED")
                .orElse(null);
        boolean sendInApp = pref == null || pref.isInAppEnabled();
        boolean sendEmail = pref == null || pref.isEmailEnabled();

        if (sendInApp) {
            User user = userRepository.findById(event.userId()).orElse(null);
            if (user != null) {
                notificationRepository.save(new Notification(user, "TRANSACTION_POSTED", title, message));
            }
        }

        if (!sendEmail) {
            return;
        }

        try {
            SimpleMailMessage mail = new SimpleMailMessage();
            mail.setFrom(fromAddress);
            mail.setTo(event.email());
            mail.setSubject("NFP: Transaction alert (" + event.reference() + ")");
            mail.setText("""
                    Dear %s,

                    %s
                    Details: %s

                    NFP
                    Simulated banking application. No real money.
                    """.formatted(event.firstName(), message, event.description()));
            mailSender.send(mail);
        } catch (MailException ex) {
            log.warn("Failed to deliver transaction email for {}: {}", event.reference(), ex.getMessage());
        }
    }
}
