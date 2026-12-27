package pet.project.notification;

/**
 * Порт отправки писем. В монолите реализуется публикацией события в RabbitMQ,
 * а фактическую доставку выполняет notification-service.
 */
public interface EmailSender {
    boolean sendMessage(String toEmail, String subject, String text);
    boolean sendHtmlMessage(String toEmail, String subject, String htmlText);
}
