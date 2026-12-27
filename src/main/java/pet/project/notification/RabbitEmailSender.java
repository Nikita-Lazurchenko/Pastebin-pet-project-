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
    public boolean sendPasswordResetEmail(String toEmail, String resetLink) {
        return publish(EmailRequestedEvent.create(EmailType.PASSWORD_RESET, toEmail, resetLink));
    }

    @Override
    public boolean sendPasteAccessEmail(String toEmail, String confirmationLink) {
        return publish(EmailRequestedEvent.create(EmailType.PASTE_ACCESS, toEmail, confirmationLink));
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
}
