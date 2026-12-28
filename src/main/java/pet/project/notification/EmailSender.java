package pet.project.notification;

/**
 * Порт отправки писем. В монолите реализуется публикацией события в RabbitMQ,
 * а фактическую доставку выполняет notification-service.
 */
public interface EmailSender {
    boolean sendPasteAccessEmail(String toEmail, String confirmationLink);
}
