package pet.project.notification.messaging;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record EmailRequestedEvent(
        UUID eventId,
        int schemaVersion,
        EmailType type,
        String recipient,
        String actionUrl,
        Instant occurredAt
) {
    public static final int CURRENT_SCHEMA_VERSION = 2;

    public EmailRequestedEvent {
        Objects.requireNonNull(eventId, "eventId must not be null");
        if (schemaVersion <= 0) {
            throw new IllegalArgumentException("schemaVersion must be positive");
        }
        Objects.requireNonNull(type, "type must not be null");
        if (recipient == null || recipient.isBlank()) {
            throw new IllegalArgumentException("recipient must not be blank");
        }
        if (actionUrl == null || actionUrl.isBlank()) {
            throw new IllegalArgumentException("actionUrl must not be blank");
        }
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    public static EmailRequestedEvent create(EmailType type, String recipient, String actionUrl) {
        return new EmailRequestedEvent(
                UUID.randomUUID(),
                CURRENT_SCHEMA_VERSION,
                type,
                recipient,
                actionUrl,
                Instant.now()
        );
    }
}
