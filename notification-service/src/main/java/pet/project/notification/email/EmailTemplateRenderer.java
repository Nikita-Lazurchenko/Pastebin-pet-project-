package pet.project.notification.email;

import org.springframework.stereotype.Component;
import pet.project.notification.messaging.EmailRequestedEvent;

@Component
public class EmailTemplateRenderer {

    public RenderedEmail render(EmailRequestedEvent event) {
        return switch (event.type()) {
            case PASSWORD_RESET -> passwordReset(event.actionUrl());
            case PASTE_ACCESS -> pasteAccess(event.actionUrl());
        };
    }

    private RenderedEmail passwordReset(String link) {
        String text = ("Здравствуйте!\n\n" +
                "Для восстановления пароля Pastebin перейдите по ссылке:\n%s\n\n" +
                "Ссылка действует ограниченное время и может быть использована только один раз.\n" +
                "Если вы не запрашивали восстановление пароля, просто проигнорируйте это письмо.")
                .formatted(link);
        String html = """
                <h3>Восстановление пароля Pastebin</h3>
                <p>Для восстановления пароля перейдите по ссылке:</p>
                <p><a href="%s">Восстановить пароль</a></p>
                <p><small>Ссылка действует ограниченное время и может быть использована только один раз. Если вы не запрашивали восстановление пароля, просто проигнорируйте это письмо.</small></p>
                """.formatted(escapeHtml(link));
        return new RenderedEmail("Восстановление пароля Pastebin", text, html);
    }

    private RenderedEmail pasteAccess(String link) {
        String text = ("Здравствуйте!\n\n" +
                "Вы запросили доступ к защищённой пасте Pastebin.\n" +
                "Для подтверждения входа перейдите по ссылке:\n%s\n\n" +
                "Ссылка действительна 3 минуты и может быть использована только один раз.\n" +
                "Если вы не запрашивали доступ, просто проигнорируйте это письмо.")
                .formatted(link);
        String html = """
                <h3>Двухфакторная аутентификация</h3>
                <p>Вы запросили доступ к защищённой пасте Pastebin.</p>
                <p>Для подтверждения входа перейдите по ссылке (ссылка действительна 3 минуты):</p>
                <p><a href="%s" style="display:inline-block; background:#007bff; color:#fff; padding:10px 20px; text-decoration:none; border-radius:5px;">Подтвердить вход</a></p>
                <p><small>Ссылка может быть использована только один раз. Если вы не запрашивали доступ, просто проигнорируйте это письмо.</small></p>
                """.formatted(escapeHtml(link));
        return new RenderedEmail("Подтверждение доступа к пасте", text, html);
    }

    private String escapeHtml(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
