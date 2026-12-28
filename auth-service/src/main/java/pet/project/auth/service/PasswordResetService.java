package pet.project.auth.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pet.project.auth.config.RevokingJdbcAuthorizationService;
import pet.project.auth.domain.User;
import pet.project.auth.messaging.PasswordResetEmailPublisher;
import pet.project.auth.repository.UserRepository;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;

@Service
public class PasswordResetService {
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final String KEY_PREFIX = "auth:password-reset:";

    private final SecureRandom secureRandom = new SecureRandom();
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final StringRedisTemplate redisTemplate;
    private final PasswordResetEmailPublisher emailPublisher;
    private final RevokingJdbcAuthorizationService authorizationService;
    private final String resetUrl;
    private final Duration tokenTtl;

    public PasswordResetService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            StringRedisTemplate redisTemplate,
            PasswordResetEmailPublisher emailPublisher,
            RevokingJdbcAuthorizationService authorizationService,
            @Value("${auth.password-reset.url:http://localhost:8080/reset-password}") String resetUrl,
            @Value("${auth.password-reset.ttl:15m}") Duration tokenTtl) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.redisTemplate = redisTemplate;
        this.emailPublisher = emailPublisher;
        this.authorizationService = authorizationService;
        this.resetUrl = resetUrl;
        this.tokenTtl = tokenTtl;
    }

    /**
     * Всегда завершается без исключения для неизвестного пользователя,
     * чтобы контроллер мог вернуть нейтральный ответ.
     */
    public void requestReset(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return;
        }
        String trimmed = identifier.trim();
        User user = userRepository.findByUsernameOrEmail(trimmed, trimmed).orElse(null);
        if (user == null) {
            log.info("Password reset requested for unknown account");
            return;
        }
        String token = generateToken();
        String key = KEY_PREFIX + hashToken(token);
        String url = resetUrl + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
        try {
            redisTemplate.opsForValue().set(key, user.getId().toString(), tokenTtl);
        } catch (RuntimeException e) {
            log.error("Could not store password reset token in Redis", e);
            return;
        }
        if (!emailPublisher.publish(user.getEmail(), url)) {
            try {
                redisTemplate.delete(key);
            } catch (RuntimeException e) {
                log.warn("Could not remove unused password reset token", e);
            }
        }
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        validatePassword(newPassword);
        if (token == null || token.isBlank()) {
            throw new InvalidPasswordResetException("Ссылка недействительна или истекла");
        }
        String key = KEY_PREFIX + hashToken(token);
        String userId;
        try {
            userId = redisTemplate.opsForValue().getAndDelete(key);
        } catch (RuntimeException e) {
            log.error("Could not read password reset token from Redis", e);
            throw new InvalidPasswordResetException("Не удалось обработать ссылку. Попробуйте позже");
        }
        if (userId == null) {
            throw new InvalidPasswordResetException("Ссылка недействительна или истекла");
        }
        Long id;
        try {
            id = Long.valueOf(userId);
        } catch (NumberFormatException e) {
            throw new InvalidPasswordResetException("Ссылка недействительна или истекла");
        }
        User user = userRepository.findById(id)
                .orElseThrow(() -> new InvalidPasswordResetException("Ссылка недействительна или истекла"));
        user.changePassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        // Удаляет все OAuth2-авторизации пользователя из PostgreSQL (oauth2_authorization):
        // старые refresh-токены и коды авторизации перестают работать, токены других пользователей не затрагиваются.
        authorizationService.revokeAllForPrincipal(user.getUsername());
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 6) {
            throw new IllegalArgumentException("Минимум 6 символов");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Пароль слишком длинный");
        }
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
