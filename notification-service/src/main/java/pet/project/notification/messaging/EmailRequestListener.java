package pet.project.notification.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pet.project.notification.config.RabbitConfig;
import pet.project.notification.email.EmailDeliveryException;
import pet.project.notification.email.SmtpEmailSender;

@Component
public class EmailRequestListener {
    private static final Logger log = LoggerFactory.getLogger(EmailRequestListener.class);
    private static final int MAX_ATTEMPTS = 3;

    private final SmtpEmailSender emailSender;

    public EmailRequestListener(SmtpEmailSender emailSender) {
        this.emailSender = emailSender;
    }

    @RabbitListener(queues = RabbitConfig.EMAIL_QUEUE)
    public void onEmailRequested(EmailRequestedEvent event) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                emailSender.send(event);
                return;
            } catch (EmailDeliveryException e) {
                if (attempt == MAX_ATTEMPTS) {
                    log.error("Email event {} failed after {} attempts; moving to DLQ",
                            event.eventId(), MAX_ATTEMPTS, e);
                    throw new AmqpRejectAndDontRequeueException("Email delivery failed", e);
                }
                log.warn("Email event {} attempt {} failed: {}",
                        event.eventId(), attempt, e.getMessage());
                try {
                    Thread.sleep(500L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AmqpRejectAndDontRequeueException("Email delivery interrupted", e);
                }
            }
        }
    }
}
