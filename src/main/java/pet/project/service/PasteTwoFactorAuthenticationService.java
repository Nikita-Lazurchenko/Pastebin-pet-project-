package pet.project.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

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
    private final EmailService emailService;

    public void sendLinkToEmail(String pasteHash, String email) {
        String hashTwoFactorAuthentication = generateTwoFactorAuthenticationHash();

        String redisKey = "2fa:" + pasteHash + ":" + email;
        stringRedisTemplate.opsForValue().set(redisKey, hashTwoFactorAuthentication, Duration.ofMinutes(3));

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

        emailService.sendHtmlMessage(email, subject, htmlContent);
    }

    public Boolean checkHashTwoFactorAuthentication(String pasteHash, String hashTwoFactorAuthentication, String email) {
        String redisKey = "2fa:" + pasteHash + ":" + email;
        String hashFromRedis = stringRedisTemplate.opsForValue().get(redisKey);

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