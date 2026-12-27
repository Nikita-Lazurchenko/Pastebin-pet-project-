package pet.project.notification.messaging;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record EmailRequestedEvent(
        UUID eventId,
        int schemaVersion,
        EmailType type,
        String recipient,
        String subject,
        String textBody,
        String htmlBody,
        Instant occurredAt
) {
    public static final int CURRENT_SCHEMA_VERSION = 1;

    public EmailRequestedEvent {
        Objects.requireNonNull(eventId, "eventId must not be null");
        if (schemaVersion <= 0) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
        Objects.requireNonNull(type, "type must not be null");
        if (recipient == null || recipient.isBlank()) {
            throw new IllegalArgumentException("recipient must not be blank");
        }
        if (subject == null || subject.isBlank()) {
            throw new IllegalArgumentException("subject must not be blank");
        }
        if (textBody == null || textBody.isBlank()) {
            throw new IllegalArgumentException("textBody must not be blank");
        }
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    public static EmailRequestedEvent create(
            EmailType type,
            String recipient,
            String subject,
            String textBody,
            String htmlBody
    ) {
        return new EmailRequestedEvent(
                UUID.randomUUID(),
                CURRENT_SCHEMA_VERSION,
                type,
                recipient,
                subject,
                textBody,
                htmlBody,
                Instant.now()
        );
    }
}
