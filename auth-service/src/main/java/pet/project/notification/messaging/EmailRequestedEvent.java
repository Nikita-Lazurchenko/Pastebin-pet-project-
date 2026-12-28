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
        Objects.requireNonNull(eventId);
        if (schemaVersion <= 0) throw new IllegalArgumentException("schemaVersion must be positive");
        Objects.requireNonNull(type);
        if (recipient == null || recipient.isBlank()) throw new IllegalArgumentException("recipient must not be blank");
        if (actionUrl == null || actionUrl.isBlank()) throw new IllegalArgumentException("actionUrl must not be blank");
        Objects.requireNonNull(occurredAt);
    }

    public static EmailRequestedEvent passwordReset(String recipient, String resetUrl) {
        return new EmailRequestedEvent(UUID.randomUUID(), CURRENT_SCHEMA_VERSION,
                EmailType.PASSWORD_RESET, recipient, resetUrl, Instant.now());
    }
}
