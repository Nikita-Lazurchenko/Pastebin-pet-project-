package pet.project.notification.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import pet.project.notification.config.NotificationDeliveryProperties;
import pet.project.notification.config.RabbitConfig;
import pet.project.notification.email.EmailDeliveryException;
import pet.project.notification.email.SmtpEmailSender;
import pet.project.notification.idempotency.ProcessedEventStore;

@Component
public class EmailRequestListener {
    private static final Logger log = LoggerFactory.getLogger(EmailRequestListener.class);

    private final SmtpEmailSender emailSender;
    private final ProcessedEventStore processedEventStore;
    private final NotificationDeliveryProperties properties;

    public EmailRequestListener(SmtpEmailSender emailSender,
                                ProcessedEventStore processedEventStore,
                                NotificationDeliveryProperties properties) {
        this.emailSender = emailSender;
        this.processedEventStore = processedEventStore;
        this.properties = properties;
    }

    @RabbitListener(queues = RabbitConfig.EMAIL_QUEUE)
    public void onEmailRequested(EmailRequestedEvent event) {
        if (!processedEventStore.claim(event.eventId())) {
            log.info("Email event {} already processed; ignoring duplicate", event.eventId());
            return;
        }
        try {
            deliverWithRetry(event);
        } catch (RuntimeException e) {
            releaseQuietly(event);
            if (e instanceof AmqpRejectAndDontRequeueException reject) {
                throw reject;
            }
            log.error("Email event {} failed; moving to DLQ", event.eventId(), e);
            throw new AmqpRejectAndDontRequeueException("Email delivery failed", e);
        }
    }

    private void deliverWithRetry(EmailRequestedEvent event) {
        int maxAttempts = Math.max(1, properties.getMaxAttempts());
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                emailSender.send(event);
                return;
            } catch (EmailDeliveryException e) {
                if (attempt == maxAttempts) {
                    log.error("Email event {} failed after {} attempts", event.eventId(), maxAttempts, e);
                    throw e;
                }
                log.warn("Email event {} attempt {} failed: {}", event.eventId(), attempt, e.getMessage());
                sleep(properties.backoffAfterAttempt(attempt), event);
            }
        }
    }

    private void sleep(java.time.Duration backoff, EmailRequestedEvent event) {
        if (backoff.isZero() || backoff.isNegative()) {
            return;
        }
        try {
            Thread.sleep(backoff.toMillis());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AmqpRejectAndDontRequeueException(
                    "Email delivery interrupted for event " + event.eventId(), interrupted);
        }
    }

    private void releaseQuietly(EmailRequestedEvent event) {
        try {
            processedEventStore.release(event.eventId());
        } catch (RuntimeException releaseError) {
            log.error("Could not release idempotency key for event {}", event.eventId(), releaseError);
        }
    }
}
