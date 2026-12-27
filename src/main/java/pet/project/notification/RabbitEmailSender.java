package pet.project.notification;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;
import pet.project.notification.config.RabbitConfig;
import pet.project.notification.messaging.EmailRequestedEvent;
import pet.project.notification.messaging.EmailType;

@Slf4j
@Service
@RequiredArgsConstructor
public class RabbitEmailSender implements EmailSender {
    private final RabbitTemplate rabbitTemplate;

    @Override
    public boolean sendMessage(String toEmail, String subject, String text) {
        return publish(EmailRequestedEvent.create(
                EmailType.PASSWORD_RESET, toEmail, subject, text, null));
    }

    @Override
    public boolean sendHtmlMessage(String toEmail, String subject, String htmlText) {
        String plainText = htmlToPlainText(htmlText);
        return publish(EmailRequestedEvent.create(
                EmailType.PASTE_ACCESS, toEmail, subject, plainText, htmlText));
    }

    private boolean publish(EmailRequestedEvent event) {
        try {
            rabbitTemplate.convertAndSend(
                    RabbitConfig.EVENTS_EXCHANGE, RabbitConfig.EMAIL_ROUTING_KEY, event);
            log.info("Email event {} of type {} published for {}",
                    event.eventId(), event.type(), event.recipient());
            return true;
        } catch (RuntimeException e) {
            log.error("Could not publish email event of type {} for {}",
                    event.type(), event.recipient(), e);
            return false;
        }
    }

    private String htmlToPlainText(String html) {
        String plain = html
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>", "\n")
                .replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ")
                .replace("&laquo;", "«")
                .replace("&raquo;", "»")
                .replace("&amp;", "&")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n\\s+", "\n")
                .trim();
        return plain.isBlank() ? "Подтверждение доступа к пасте" : plain;
    }
}
