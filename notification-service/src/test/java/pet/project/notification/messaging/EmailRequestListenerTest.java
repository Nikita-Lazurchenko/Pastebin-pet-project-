package pet.project.notification.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import pet.project.notification.config.NotificationDeliveryProperties;
import pet.project.notification.email.EmailDeliveryException;
import pet.project.notification.email.SmtpEmailSender;
import pet.project.notification.idempotency.ProcessedEventStore;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailRequestListenerTest {
    private SmtpEmailSender sender;
    private ProcessedEventStore store;
    private EmailRequestListener listener;
    private EmailRequestedEvent event;

    @BeforeEach
    void setUp() {
        sender = mock(SmtpEmailSender.class);
        store = mock(ProcessedEventStore.class);
        NotificationDeliveryProperties properties = new NotificationDeliveryProperties();
        properties.setMaxAttempts(3);
        properties.setInitialBackoff(Duration.ZERO);
        properties.setMultiplier(2.0);
        properties.setMaxBackoff(Duration.ofSeconds(1));
        listener = new EmailRequestListener(sender, store, properties);
        event = EmailRequestedEvent.create(EmailType.PASSWORD_RESET, "user@example.com", "https://app/reset?token=abc");
    }

    @Test
    void duplicateEventIsIgnored() {
        when(store.claim(event.eventId())).thenReturn(false);

        listener.onEmailRequested(event);

        verify(sender, never()).send(event);
        verify(store, never()).release(event.eventId());
    }

    @Test
    void successfulDeliveryIsMarkedProcessed() {
        when(store.claim(event.eventId())).thenReturn(true);

        listener.onEmailRequested(event);

        verify(store).claim(event.eventId());
        verify(sender).send(event);
        verify(store, never()).release(event.eventId());
    }

    @Test
    void transientFailuresAreRetried() {
        when(store.claim(event.eventId())).thenReturn(true);
        doThrow(new EmailDeliveryException("temporary", new RuntimeException()))
                .doThrow(new EmailDeliveryException("temporary", new RuntimeException()))
                .doNothing()
                .when(sender).send(event);

        listener.onEmailRequested(event);

        verify(sender, times(3)).send(event);
        verify(store, never()).release(event.eventId());
    }

    @Test
    void exhaustedRetriesReleaseKeyAndRejectToDeadLetterQueue() {
        when(store.claim(event.eventId())).thenReturn(true);
        doThrow(new EmailDeliveryException("smtp down", new RuntimeException()))
                .when(sender).send(event);

        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.onEmailRequested(event));

        verify(sender, times(3)).send(event);
        verify(store).release(event.eventId());
    }
}
