package pet.project.auth.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.DependsOn;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import java.time.Duration;
import java.util.UUID;

/**
 * Приводит default registered client (pastebin-web) в соответствие с настройками
 * {@code auth.client.*}: создаёт запись при первом старте или обновляет существующую.
 *
 * <p>При обновлении сохраняется внутренний id клиента: на него ссылаются
 * oauth2_authorization.registered_client_id и oauth2_authorization_consent.registered_client_id,
 * поэтому уже выданные authorization code/refresh-токены не теряют связь с клиентом.</p>
 *
 * <p>Является {@link InitializingBean}: синхронизация выполняется при поднятии контекста,
 * до того как веб-сервер начнёт принимать запросы. Бин создаётся после Flyway-миграции
 * схемы, так как зависит от {@link RegisteredClientRepository} поверх JdbcTemplate.</p>
 */
@DependsOn("flywayInitializer")
public class RegisteredClientInitializer implements InitializingBean {
    public static final Duration ACCESS_TOKEN_TIME_TO_LIVE = Duration.ofMinutes(15);
    public static final Duration REFRESH_TOKEN_TIME_TO_LIVE = Duration.ofHours(8);

    private static final Logger log = LoggerFactory.getLogger(RegisteredClientInitializer.class);

    private final RegisteredClientRepository registeredClientRepository;
    private final PasswordEncoder passwordEncoder;
    private final String clientId;
    private final String clientSecret;
    private final String redirectUri;
    private final String postLogoutRedirectUri;

    public RegisteredClientInitializer(
            RegisteredClientRepository registeredClientRepository,
            PasswordEncoder passwordEncoder,
            String clientId,
            String clientSecret,
            String redirectUri,
            String postLogoutRedirectUri) {
        this.registeredClientRepository = registeredClientRepository;
        this.passwordEncoder = passwordEncoder;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.redirectUri = redirectUri;
        this.postLogoutRedirectUri = postLogoutRedirectUri;
    }

    @Override
    public void afterPropertiesSet() {
        ensureRegisteredClient();
    }

    /**
     * Создаёт клиента, если его ещё нет, либо обновляет настройки существующего клиента
     * (secret, redirect/post-logout URI, grants, scopes, PKCE и TTL), сохраняя его id.
     *
     * @return актуальная сохранённая запись клиента
     */
    public RegisteredClient ensureRegisteredClient() {
        RegisteredClient existing = registeredClientRepository.findByClientId(clientId);
        RegisteredClient.Builder builder = (existing != null
                ? RegisteredClient.withId(existing.getId())
                : RegisteredClient.withId(UUID.randomUUID().toString()))
                .clientId(clientId)
                .clientSecret(passwordEncoder.encode(clientSecret))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri(redirectUri)
                .postLogoutRedirectUri(postLogoutRedirectUri)
                .scope(OidcScopes.OPENID)
                .scope(OidcScopes.PROFILE)
                .clientSettings(ClientSettings.builder()
                        .requireProofKey(true)
                        .requireAuthorizationConsent(false)
                        .build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(ACCESS_TOKEN_TIME_TO_LIVE)
                        .refreshTokenTimeToLive(REFRESH_TOKEN_TIME_TO_LIVE)
                        .reuseRefreshTokens(false)
                        .build());
        if (existing != null && existing.getClientIdIssuedAt() != null) {
            builder.clientIdIssuedAt(existing.getClientIdIssuedAt());
        }

        RegisteredClient client = builder.build();
        registeredClientRepository.save(client);
        log.info("Registered client '{}' {} in the database (internal id={}, redirectUri={})",
                clientId, existing == null ? "created" : "updated", client.getId(), redirectUri);
        return client;
    }
}
