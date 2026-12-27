package pet.project.notification;

import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService implements EmailSender{

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Override
    public boolean sendMessage(String toEmail, String subject, String text) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject(subject);
            message.setText(text);

            mailSender.send(message);
            log.info("Сообщение успешно отправлено на email: {}", toEmail);
            return true;
        } catch (Exception e) {
            log.error("Не удалось отправить письмо на email: {}", toEmail, e);
            return false;
        }
    }

    public boolean sendHtmlMessage(String toEmail, String subject, String htmlText) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(fromEmail);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(htmlText, true);

            mailSender.send(message);
            log.info("HTML сообщение успешно отправлено на email: {}", toEmail);
            return true;
        } catch (Exception e) {
            log.error("Не удалось отправить HTML письмо на email: {}", toEmail, e);
            return false;
        }
    }
}
