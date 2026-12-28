package pet.project.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.InMemoryRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;

import java.time.Duration;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Юнит-проверка логики синхронизации default client pastebin-web:
 * состав grants/scopes, PKCE, TTL, redirect/post-logout URI и сохранение внутреннего id
 * при обновлении. Реальная запись в PostgreSQL проверяется в OAuth2JdbcPersistenceIntegrationTest.
 */
class RegisteredClientInitializerTest {
    private static final String CLIENT_ID = "pastebin-web";
    private static final String REDIRECT_URI = "http://localhost:8080/login/oauth2/code/pastebin";
    private static final String POST_LOGOUT_URI = "http://localhost:8080/";

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Test
    void createsPastebinWebClientWithExpectedSettings() {
        RegisteredClientRepository repository = emptyRepository();

        RegisteredClient created = initializer(repository, REDIRECT_URI, "secret-one").ensureRegisteredClient();

        RegisteredClient stored = repository.findByClientId(CLIENT_ID);
        assertNotNull(stored);
        assertEquals(created.getId(), stored.getId());
        assertEquals(CLIENT_ID, stored.getClientId());
        assertEquals(Set.of(ClientAuthenticationMethod.CLIENT_SECRET_BASIC), stored.getClientAuthenticationMethods());
        assertEquals(Set.of(AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN),
                stored.getAuthorizationGrantTypes());
        assertEquals(Set.of(REDIRECT_URI), stored.getRedirectUris());
        assertEquals(Set.of(POST_LOGOUT_URI), stored.getPostLogoutRedirectUris());
        assertEquals(Set.of(OidcScopes.OPENID, OidcScopes.PROFILE), stored.getScopes());
        assertTrue(stored.getClientSettings().isRequireProofKey(), "PKCE (requireProofKey) должен быть включён");
        assertFalse(stored.getClientSettings().isRequireAuthorizationConsent());
        assertEquals(Duration.ofMinutes(15), stored.getTokenSettings().getAccessTokenTimeToLive());
        assertEquals(Duration.ofHours(8), stored.getTokenSettings().getRefreshTokenTimeToLive());
        assertFalse(stored.getTokenSettings().isReuseRefreshTokens(), "refresh-токены должны ротироваться");
        assertTrue(passwordEncoder.matches("secret-one", stored.getClientSecret()));
        assertFalse(stored.getClientSecret().contains("secret-one"), "секрет должен храниться только в виде хэша");
    }

    @Test
    void updatesExistingClientInPlaceKeepingInternalId() {
        InMemoryRegisteredClientRepository repository = emptyRepository();
        RegisteredClient first = initializer(repository, REDIRECT_URI, "secret-one").ensureRegisteredClient();

        RegisteredClient updated = initializer(repository, "http://localhost:8080/login/oauth2/code/changed", "secret-two")
                .ensureRegisteredClient();

        assertEquals(first.getId(), updated.getId(), "внутренний id клиента не должен меняться при обновлении");
        RegisteredClient stored = repository.findByClientId(CLIENT_ID);
        assertNotNull(stored);
        assertEquals(first.getId(), stored.getId());
        assertEquals(Set.of("http://localhost:8080/login/oauth2/code/changed"), stored.getRedirectUris());
        assertTrue(passwordEncoder.matches("secret-two", stored.getClientSecret()));
        assertFalse(passwordEncoder.matches("secret-one", stored.getClientSecret()));
        // Настройки PKCE/TTL не потерялись при обновлении.
        assertTrue(stored.getClientSettings().isRequireProofKey());
        assertEquals(Duration.ofHours(8), stored.getTokenSettings().getRefreshTokenTimeToLive());
        assertFalse(stored.getTokenSettings().isReuseRefreshTokens());
    }

    private RegisteredClientInitializer initializer(RegisteredClientRepository repository, String redirectUri, String secret) {
        return new RegisteredClientInitializer(repository, passwordEncoder, CLIENT_ID, secret, redirectUri, POST_LOGOUT_URI);
    }

    /**
     * InMemoryRegisteredClientRepository требует хотя бы одну регистрацию в конструкторе,
     * поэтому кладём туда посторонний клиент-заглушку; проверяемый pastebin-web создаёт initializer.
     */
    private static InMemoryRegisteredClientRepository emptyRepository() {
        RegisteredClient placeholder = RegisteredClient.withId("placeholder")
                .clientId("placeholder-client")
                .clientSecret("placeholder-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost/placeholder")
                .build();
        return new InMemoryRegisteredClientRepository(placeholder);
    }
}
