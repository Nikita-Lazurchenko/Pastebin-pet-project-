package pet.project.ott;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.ott.OneTimeToken;
import org.springframework.security.web.authentication.ott.OneTimeTokenGenerationSuccessHandler;
import org.springframework.security.web.util.UrlUtils;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import pet.project.database.entity.User;
import pet.project.database.repository.UserRepository;
import pet.project.service.EmailService;

import java.io.IOException;

@Slf4j
@Component
@RequiredArgsConstructor
public class OttSuccessHandler implements OneTimeTokenGenerationSuccessHandler{
    private final EmailService emailService;
    private final UserRepository userRepository;

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, OneTimeToken oneTimeToken) throws IOException {
        String magicLink = UriComponentsBuilder.fromUriString(UrlUtils.buildFullRequestUrl(request))
                .replacePath(request.getContextPath())
                .replaceQuery(null)
                .fragment(null)
                .path("/login/ott")
                .queryParam("token", oneTimeToken.getTokenValue())
                .toUriString();
        log.info("Password recovery link generated for user {}", oneTimeToken.getUsername());

        User user = userRepository.findUserByUsername(oneTimeToken.getUsername()).orElseThrow();

        String subject = "Восстановление пароля Pastebin";
        String text = ("Для восстановления пароля перейдите по ссылке:\n%s\n\n" +
                "Если вы не запрашивали восстановление пароля, просто проигнорируйте это письмо.")
                .formatted(magicLink);
        boolean sent = emailService.sendMessage(user.getEmail(), subject, text);
        if (!sent) {
            response.sendRedirect("/login/ott?error=true");
            return;
        }

        response.sendRedirect("/login/ott?sent=true");
    }
}
