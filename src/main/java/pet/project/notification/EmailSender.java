package pet.project.notification;

public interface EmailSender {
    boolean sendMessage(String toEmail, String subject, String text);
    boolean sendHtmlMessage(String toEmail, String subject, String htmlText);
}