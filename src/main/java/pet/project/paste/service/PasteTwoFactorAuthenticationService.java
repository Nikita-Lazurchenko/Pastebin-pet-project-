package pet.project.paste.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import pet.project.notification.EmailSender;

import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class PasteTwoFactorAuthenticationService {

    @Value("${spring.application.url}")
    private String baseUrl;

    private final StringRedisTemplate stringRedisTemplate;
    private final EmailSender emailSender;

    public boolean sendLinkToEmail(String pasteHash, String email) {
        if (email == null || email.isBlank()) {
            log.error("Cannot send 2FA link for paste {}: recipient email is empty", pasteHash);
            return false;
        }

        String hashTwoFactorAuthentication = generateTwoFactorAuthenticationHash();

        String redisKey = "2fa:" + pasteHash + ":" + email;
        try {
            stringRedisTemplate.opsForValue().set(redisKey, hashTwoFactorAuthentication, Duration.ofMinutes(3));
        } catch (RuntimeException e) {
            log.error("Could not store 2FA token in Redis for paste {}", pasteHash, e);
            return false;
        }

        String link = String.format("%s/%s/2fa/%s", baseUrl, pasteHash, hashTwoFactorAuthentication);

        String subject = "Подтверждение доступа к пасте";
        String htmlContent = String.format(
                "<h3>Двухфакторная аутентификация</h3>" +
                        "<p>Вы получили это письмо, так как запросили доступ к защищенной пасте.</p>" +
                        "<p>Для подтверждения входа перейдите по ссылке (ссылка действительна 3 минуты):</p>" +
                        "<a href='%s' style='display:inline-block; background:#007bff; color:#fff; padding:10px 20px; text-decoration:none; border-radius:5px;'>Подтвердить вход</a>" +
                        "<br/><br/><small>Если ссылка не работает, скопируйте её: %s</small>",
                link, link
        );

        boolean sent = false;
        try {
            sent = emailSender.sendHtmlMessage(email, subject, htmlContent);
        } catch (RuntimeException e) {
            log.error("Could not send 2FA email for paste {}", pasteHash, e);
        }

        if (!sent) {
            try {
                stringRedisTemplate.delete(redisKey);
            } catch (RuntimeException e) {
                log.warn("Could not remove unused 2FA token from Redis for paste {}", pasteHash, e);
            }
            return false;
        }
        return true;
    }

    public Boolean checkHashTwoFactorAuthentication(String pasteHash, String hashTwoFactorAuthentication, String email) {
        String redisKey = "2fa:" + pasteHash + ":" + email;
        String hashFromRedis;
        try {
            hashFromRedis = stringRedisTemplate.opsForValue().get(redisKey);
        } catch (RuntimeException e) {
            log.error("Could not read 2FA token from Redis for paste {}", pasteHash, e);
            return false;
        }

        if (hashFromRedis != null && hashFromRedis.equals(hashTwoFactorAuthentication)) {
            stringRedisTemplate.delete(redisKey);
            return true;
        }

        return false;
    }

    private String generateTwoFactorAuthenticationHash() {
        UUID uuid = UUID.randomUUID();
        ByteBuffer bb = ByteBuffer.wrap(new byte[16]);
        bb.putLong(uuid.getMostSignificantBits());
        bb.putLong(uuid.getLeastSignificantBits());

        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(bb.array());
    }
}
