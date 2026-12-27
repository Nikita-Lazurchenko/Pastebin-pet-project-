package pet.project.notification.email;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import pet.project.notification.messaging.EmailRequestedEvent;
import pet.project.notification.messaging.EmailType;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SmtpEmailSenderTest {
    private JavaMailSender mailSender;
    private SmtpEmailSender sender;
    private EmailTemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenAnswer(invocation ->
                new MimeMessage(Session.getInstance(new Properties())));
        renderer = new EmailTemplateRenderer();
        sender = new SmtpEmailSender(mailSender, "noreply@example.com", renderer);
    }

    @Test
    void sendsHtmlMultipartEmailForPasteAccess() {
        EmailRequestedEvent event = EmailRequestedEvent.create(
                EmailType.PASTE_ACCESS, "user@example.com", "https://app/hash/2fa/token");

        sender.send(event);

        verify(mailSender).send(any(MimeMessage.class));
    }

    @Test
    void wrapsSmtpFailureIntoDeliveryException() {
        EmailRequestedEvent event = EmailRequestedEvent.create(
                EmailType.PASSWORD_RESET, "user@example.com", "https://app/reset?token=abc");
        doThrow(new MailSendException("smtp down")).when(mailSender).send(any(MimeMessage.class));

        EmailDeliveryException exception = assertThrows(EmailDeliveryException.class, () -> sender.send(event));
        assertTrue(exception.getMessage().contains(event.eventId().toString()));
    }

    @Test
    void rendersBothTemplateTypesAndEscapesHtml() {
        EmailRequestedEvent reset = EmailRequestedEvent.create(
                EmailType.PASSWORD_RESET, "a@example.com", "https://app/reset?token=a&next=b");
        EmailRequestedEvent access = EmailRequestedEvent.create(
                EmailType.PASTE_ACCESS, "b@example.com", "https://app/hash/2fa/token");

        RenderedEmail resetEmail = renderer.render(reset);
        RenderedEmail accessEmail = renderer.render(access);

        assertEquals("Восстановление пароля Pastebin", resetEmail.subject());
        assertTrue(resetEmail.textBody().contains("https://app/reset?token=a&next=b"));
        assertTrue(resetEmail.htmlBody().contains("https://app/reset?token=a&amp;next=b"));
        assertEquals("Подтверждение доступа к пасте", accessEmail.subject());
        assertTrue(accessEmail.htmlBody().contains("https://app/hash/2fa/token"));
        assertTrue(accessEmail.textBody().contains("3 минуты"));
    }
}
