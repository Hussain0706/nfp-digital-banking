package com.meridian.bank.auth.event;

import com.meridian.bank.auth.entity.OtpPurpose;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OtpEmailEventListener {

    private static final Logger log = LoggerFactory.getLogger(OtpEmailEventListener.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public OtpEmailEventListener(
            JavaMailSender mailSender,
            @Value("${app.mail.from:no-reply@meridianbank.example.com}") String fromAddress) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Async("bankAsyncExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOtpEmailRequested(OtpEmailRequestedEvent event) {
        String subject = switch (event.purpose()) {
            case EMAIL_VERIFICATION -> "NFP: Verify your email address";
            case PASSWORD_RESET -> "NFP: Password reset verification code";
            case PIN_RESET -> "NFP: Transaction PIN reset verification code";
        };

        String body = """
                Dear %s,

                Your one-time verification code is: %s

                This code expires in %d minutes and can be used once.
                If you did not request this code, please ignore this email.

                NFP
                Simulated banking application. No real money.
                """.formatted(event.firstName(), event.otpCode(), event.validMinutes());

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(event.recipientEmail());
            message.setSubject(subject);
            message.setText(body);
            mailSender.send(message);
        } catch (MailException ex) {
            // Never log the OTP code or fail a committed transaction because of an SMTP error.
            log.warn("Failed to deliver {} email: {}", event.purpose(), ex.getMessage());
        }
    }
}
