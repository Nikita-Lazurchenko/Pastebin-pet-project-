package pet.project.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;
import pet.project.auth.config.RevokingJdbcAuthorizationService;
import pet.project.auth.domain.User;
import pet.project.auth.messaging.PasswordResetEmailPublisher;
import pet.project.auth.repository.UserRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Сброс пароля должен менять пароль пользователя и отзывать его OAuth2-авторизации
 * (через RevokingJdbcAuthorizationService -> DELETE из oauth2_authorization).
 * Реальный отзыв refresh-токенов в PostgreSQL проверяется в OAuth2JdbcPersistenceIntegrationTest
 * и живой проверкой flow.
 */
class PasswordResetServiceTest {
    private static final String TOKEN = "reset-token";
    private static final Duration TTL = Duration.ofMinutes(15);

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private PasswordResetEmailPublisher emailPublisher;
    private RevokingJdbcAuthorizationService authorizationService;
    private PasswordResetService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        emailPublisher = mock(PasswordResetEmailPublisher.class);
        authorizationService = mock(RevokingJdbcAuthorizationService.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new PasswordResetService(userRepository, passwordEncoder, redisTemplate, emailPublisher,
                authorizationService, "http://localhost:8080/reset-password", TTL);
    }

    @Test
    void resetPasswordChangesPasswordAndRevokesAllAuthorizationsOfUser() throws Exception {
        User user = mock(User.class);
        when(user.getId()).thenReturn(42L);
        when(user.getUsername()).thenReturn("alice");
        when(valueOperations.getAndDelete(resetKey(TOKEN))).thenReturn("42");
        when(userRepository.findById(42L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("new-secret")).thenReturn("encoded-new-secret");

        service.resetPassword(TOKEN, "new-secret");

        verify(user).changePassword("encoded-new-secret");
        verify(userRepository).save(user);
        verify(authorizationService).revokeAllForPrincipal("alice");
    }

    @Test
    void invalidOrExpiredTokenDoesNotTouchUserOrAuthorizations() throws Exception {
        when(valueOperations.getAndDelete(resetKey("expired-token"))).thenReturn(null);

        assertThrows(InvalidPasswordResetException.class,
                () -> service.resetPassword("expired-token", "new-secret"));

        verifyNoInteractions(userRepository, authorizationService);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void tooShortPasswordIsRejectedBeforeTokenIsConsumed() {
        assertThrows(IllegalArgumentException.class,
                () -> service.resetPassword(TOKEN, "12345"));

        verifyNoInteractions(redisTemplate, userRepository, authorizationService);
    }

    private static String resetKey(String token) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        return "auth:password-reset:" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
    }
}
