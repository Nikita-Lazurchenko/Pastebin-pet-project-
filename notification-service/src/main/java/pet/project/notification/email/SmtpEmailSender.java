package pet.project.notification.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import pet.project.notification.messaging.EmailRequestedEvent;

@Service
public class SmtpEmailSender {
    private static final Logger log = LoggerFactory.getLogger(SmtpEmailSender.class);

    private final JavaMailSender mailSender;
    private final String fromEmail;

    public SmtpEmailSender(JavaMailSender mailSender,
                           @Value("${spring.mail.username}") String fromEmail) {
        this.mailSender = mailSender;
        this.fromEmail = fromEmail;
    }

    public void send(EmailRequestedEvent event) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(fromEmail);
            helper.setTo(event.recipient());
            helper.setSubject(event.subject());
            if (event.htmlBody() == null || event.htmlBody().isBlank()) {
                helper.setText(event.textBody(), false);
            } else {
                helper.setText(event.textBody(), event.htmlBody());
            }
            mailSender.send(message);
            log.info("Email event {} sent to {}", event.eventId(), event.recipient());
        } catch (MessagingException | MailException e) {
            throw new EmailDeliveryException("Could not send email event " + event.eventId(), e);
        }
    }
}
