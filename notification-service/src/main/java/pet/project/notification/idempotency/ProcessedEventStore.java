package pet.project.notification.idempotency;

import java.util.UUID;

public interface ProcessedEventStore {
    boolean claim(UUID eventId);
    void release(UUID eventId);
}
