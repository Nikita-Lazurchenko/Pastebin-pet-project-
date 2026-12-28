package pet.project.auth.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import pet.project.auth.config.RabbitConfig;
import pet.project.notification.messaging.EmailRequestedEvent;

@Component
public class PasswordResetEmailPublisher {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetEmailPublisher.class);
    private final RabbitTemplate rabbitTemplate;

    public PasswordResetEmailPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    public boolean publish(String recipient, String resetUrl) {
        EmailRequestedEvent event = EmailRequestedEvent.passwordReset(recipient, resetUrl);
        try {
            rabbitTemplate.convertAndSend(RabbitConfig.EVENTS_EXCHANGE, RabbitConfig.EMAIL_ROUTING_KEY, event);
            log.info("Password reset email event {} published", event.eventId());
            return true;
        } catch (RuntimeException e) {
            log.error("Could not publish password reset email event {}", event.eventId(), e);
            return false;
        }
    }
}
