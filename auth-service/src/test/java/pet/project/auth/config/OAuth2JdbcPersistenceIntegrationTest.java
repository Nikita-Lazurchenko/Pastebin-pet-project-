package pet.project.auth.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Интеграционные проверки персистентного OAuth2-состояния на реальном PostgreSQL (pastebin_auth):
 * <ul>
 *     <li>идемпотентность Flyway-миграции V1__create_auth_schema.sql и search_path=auth через HikariCP schema;</li>
 *     <li>создание/обновление registered client pastebin-web-подобного клиента в БД (id сохраняется);</li>
 *     <li>authorization (access+refresh) и consent читаются новыми экземплярами JDBC-сервисов
 *     ("рестарт");</li>
 *     <li>revokeAllForPrincipal удаляет refresh/access-авторизации только целевого пользователя.</li>
 * </ul>
 *
 * <p>Тесты работают только с собственными уникальными client_id/principal (суффикс runId)
 * и удаляют их за собой. Существующие пользователь n1kita и клиент pastebin-web не изменяются.
 * Если PostgreSQL/переменные окружения недоступны, класс пропускается (assumption), а не падает,
 * поэтому offline-прогон без БД остаётся зелёным.</p>
 *
 * <p>Для запуска: задайте AUTH_DB_PASSWORD или DB_PASSWORD (и при необходимости AUTH_DB_URL /
 * AUTH_DB_USERNAME; по умолчанию jdbc:postgresql://localhost:5432/pastebin_auth / auth_service).</p>
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OAuth2JdbcPersistenceIntegrationTest {
    private static final PasswordEncoder PASSWORD_ENCODER = new BCryptPasswordEncoder();

    private HikariDataSource dataSource;
    private JdbcTemplate jdbcTemplate;

    private final String runId = UUID.randomUUID().toString().substring(0, 8);
    /** Клиент, который создаётся в @BeforeEach для тестов авторизаций/согласий/отзыва. */
    private String clientId;
    private String registeredClientId;
    private RegisteredClient registeredClient;
    /** Отдельный client_id для проверки сидинга/обновления RegisteredClientInitializer. */
    private String seededClientId;

    @BeforeAll
    void setUpDatabase() {
        String password = firstNonBlank(System.getenv("AUTH_DB_PASSWORD"), System.getenv("DB_PASSWORD"));
        Assumptions.assumeTrue(password != null,
                "PostgreSQL-интеграционные тесты пропущены: не задан AUTH_DB_PASSWORD/DB_PASSWORD");
        String url = firstNonBlank(System.getenv("AUTH_DB_URL"), "jdbc:postgresql://localhost:5432/pastebin_auth");
        String username = firstNonBlank(System.getenv("AUTH_DB_USERNAME"), "auth_service");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(username);
        config.setPassword(password);
        // То же самое, что spring.datasource.hikari.schema=auth в application.yml.
        config.setSchema("auth");
        config.setMaximumPoolSize(2);
        config.setConnectionTimeout(5000);
        config.setInitializationFailTimeout(5000);
        config.setPoolName("auth-it-pool");
        try {
            dataSource = new HikariDataSource(config);
        } catch (RuntimeException e) {
            Assumptions.assumeTrue(false, "PostgreSQL pastebin_auth недоступна, интеграционные тесты пропущены: "
                    + e.getMessage());
        }

        jdbcTemplate = new JdbcTemplate(dataSource);
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration/V1__create_auth_schema.sql"));
        // Скрипт идемпотентен: применяем дважды, как при повторных стартах сервиса.
        populator.execute(dataSource);
        populator.execute(dataSource);

        assertEquals("auth", jdbcTemplate.queryForObject("SELECT current_schema()", String.class),
                "HikariCP schema=auth должен выставлять search_path=auth для JDBC-реализаций SAS");

        clientId = "it-pastebin-web-" + runId;
        registeredClientId = "it-client-" + runId;
        seededClientId = "it-seed-" + runId;
    }

    @AfterAll
    void tearDownDatabase() {
        if (dataSource != null) {
            dataSource.close();
        }
    }

    @BeforeEach
    void createTestClientAndCleanStaleRows() {
        cleanupTestRows();
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        registeredClient = RegisteredClient.withId(registeredClientId)
                .clientId(clientId)
                .clientSecret(PASSWORD_ENCODER.encode("it-client-secret"))
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                .redirectUri("http://localhost:8080/login/oauth2/code/pastebin")
                .postLogoutRedirectUri("http://localhost:8080/")
                .scope(OidcScopes.OPENID)
                .scope(OidcScopes.PROFILE)
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(false).build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofMinutes(15))
                        .refreshTokenTimeToLive(Duration.ofHours(8))
                        .reuseRefreshTokens(false)
                        .build())
                .clientIdIssuedAt(now)
                .build();
        new JdbcRegisteredClientRepository(jdbcTemplate).save(registeredClient);
    }

    @AfterEach
    void cleanupAfterTest() {
        cleanupTestRows();
    }

    @Test
    void registeredClientIsCreatedThenUpdatedInPlaceAndSurvivesRestart() {
        PasswordEncoder encoder = PASSWORD_ENCODER;
        RegisteredClientInitializer firstStart = new RegisteredClientInitializer(
                new JdbcRegisteredClientRepository(jdbcTemplate), encoder,
                seededClientId, "first-secret",
                "http://localhost:8080/login/oauth2/code/first", "http://localhost:8080/");

        RegisteredClient created = firstStart.ensureRegisteredClient();
        String internalId = created.getId();
        assertEquals(seededClientId, created.getClientId());
        assertEquals(1, countClients(seededClientId));

        RegisteredClient stored = new JdbcRegisteredClientRepository(jdbcTemplate).findByClientId(seededClientId);
        assertNotNull(stored);
        assertClient(stored, internalId, "http://localhost:8080/login/oauth2/code/first", "first-secret");
        String issuedAtBefore = jdbcTemplate.queryForObject(
                "SELECT client_id_issued_at::text FROM oauth2_registered_client WHERE client_id = ?",
                String.class, seededClientId);

        // Имитация повторного старта с изменившимися auth.client.*: строка обновляется на месте.
        RegisteredClientInitializer secondStart = new RegisteredClientInitializer(
                new JdbcRegisteredClientRepository(jdbcTemplate), encoder,
                seededClientId, "second-secret",
                "http://localhost:8080/login/oauth2/code/second", "http://localhost:8080/");
        RegisteredClient updated = secondStart.ensureRegisteredClient();

        assertEquals(internalId, updated.getId(), "внутренний id клиента должен сохраняться при обновлении");
        assertEquals(1, countClients(seededClientId), "дубликаты client_id появляться не должны");
        String issuedAtAfter = jdbcTemplate.queryForObject(
                "SELECT client_id_issued_at::text FROM oauth2_registered_client WHERE client_id = ?",
                String.class, seededClientId);
        assertEquals(issuedAtBefore, issuedAtAfter, "client_id_issued_at должен сохраняться при обновлении");

        // Новый экземпляр репозитория читает обновлённые настройки из PostgreSQL.
        RegisteredClient reloaded = new JdbcRegisteredClientRepository(jdbcTemplate).findByClientId(seededClientId);
        assertNotNull(reloaded);
        assertClient(reloaded, internalId, "http://localhost:8080/login/oauth2/code/second", "second-secret");
        assertFalse(encoder.matches("first-secret", reloaded.getClientSecret()));
    }

    @Test
    void authorizationAndConsentAreReadableByFreshJdbcServices() {
        RegisteredClientRepository clientRepository = new JdbcRegisteredClientRepository(jdbcTemplate);
        RevokingJdbcAuthorizationService authorizationService =
                new RevokingJdbcAuthorizationService(jdbcTemplate, clientRepository);
        OAuth2AuthorizationConsentService consentService =
                new JdbcOAuth2AuthorizationConsentService(jdbcTemplate, clientRepository);

        String principal = "oauth2-it-alice-" + runId;
        String authorizationId = "it-auth-" + runId;
        String accessTokenValue = "it-access-" + runId;
        String refreshTokenValue = "it-refresh-" + runId;
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        OAuth2Authorization authorization = OAuth2Authorization.withRegisteredClient(registeredClient)
                .id(authorizationId)
                .principalName(principal)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizedScopes(Set.of(OidcScopes.OPENID, OidcScopes.PROFILE))
                .token(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, accessTokenValue,
                                now, now.plus(Duration.ofMinutes(15)), Set.of(OidcScopes.OPENID, OidcScopes.PROFILE)),
                        metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, customClaims(principal)))
                .refreshToken(new OAuth2RefreshToken(refreshTokenValue, now, now.plus(Duration.ofHours(8))))
                .build();
        authorizationService.save(authorization);
        consentService.save(OAuth2AuthorizationConsent.withId(registeredClientId, principal)
                .scope(OidcScopes.PROFILE)
                .build());

        // "Рестарт сервиса": новые экземпляры JDBC-репозиториев и сервисов поверх того же PostgreSQL.
        RegisteredClientRepository restartedClients = new JdbcRegisteredClientRepository(jdbcTemplate);
        RevokingJdbcAuthorizationService restartedAuthorizations =
                new RevokingJdbcAuthorizationService(jdbcTemplate, restartedClients);
        OAuth2AuthorizationConsentService restartedConsents =
                new JdbcOAuth2AuthorizationConsentService(jdbcTemplate, restartedClients);

        RegisteredClient reloadedClient = restartedClients.findById(registeredClientId);
        assertNotNull(reloadedClient);
        assertEquals(clientId, reloadedClient.getClientId());

        OAuth2Authorization reloaded = restartedAuthorizations.findById(authorizationId);
        assertNotNull(reloaded);
        assertEquals(principal, reloaded.getPrincipalName());
        assertEquals(AuthorizationGrantType.AUTHORIZATION_CODE, reloaded.getAuthorizationGrantType());
        assertEquals(Set.of(OidcScopes.OPENID, OidcScopes.PROFILE), reloaded.getAuthorizedScopes());
        assertNotNull(reloaded.getAccessToken());
        assertEquals(accessTokenValue, reloaded.getAccessToken().getToken().getTokenValue());
        assertEquals(now, reloaded.getAccessToken().getToken().getIssuedAt());
        assertEquals(now.plus(Duration.ofMinutes(15)), reloaded.getAccessToken().getToken().getExpiresAt());
        // Регрессия: tokenCustomizer пишет uid как Long в metadata.token.claims. Штатный Jackson-маппер
        // JdbcOAuth2AuthorizationService отклоняет java.lang.Long при чтении; кастомный маппер должен читать.
        assertEquals(78L, reloaded.getAccessToken().getClaims().get("uid"),
                "числовой кастомный claim uid должен читаться из metadata.token.claims");
        assertEquals(List.of("USER"), reloaded.getAccessToken().getClaims().get("roles"));
        assertNotNull(reloaded.getRefreshToken());
        assertEquals(refreshTokenValue, reloaded.getRefreshToken().getToken().getTokenValue());
        assertEquals(now, reloaded.getRefreshToken().getToken().getIssuedAt());
        assertEquals(now.plus(Duration.ofHours(8)), reloaded.getRefreshToken().getToken().getExpiresAt());

        OAuth2Authorization byRefreshToken =
                restartedAuthorizations.findByToken(refreshTokenValue, OAuth2TokenType.REFRESH_TOKEN);
        assertNotNull(byRefreshToken, "refresh-токен должен находиться в БД после пересоздания сервиса");
        assertEquals(authorizationId, byRefreshToken.getId());

        OAuth2AuthorizationConsent reloadedConsent = restartedConsents.findById(registeredClientId, principal);
        assertNotNull(reloadedConsent, "согласие должно находиться в БД после пересоздания сервиса");
        assertEquals(principal, reloadedConsent.getPrincipalName());
        assertEquals(Set.of(OidcScopes.PROFILE), reloadedConsent.getScopes());
    }

    @Test
    void revokeAllForPrincipalInvalidatesOnlyTargetUserTokens() {
        RegisteredClientRepository clientRepository = new JdbcRegisteredClientRepository(jdbcTemplate);
        RevokingJdbcAuthorizationService authorizationService =
                new RevokingJdbcAuthorizationService(jdbcTemplate, clientRepository);

        String alice = "oauth2-it-alice-" + runId;
        String bob = "oauth2-it-bob-" + runId;
        String aliceAuth1 = "it-auth-alice-1-" + runId;
        String aliceAuth2 = "it-auth-alice-2-" + runId;
        String bobAuth = "it-auth-bob-1-" + runId;
        String aliceRefresh1 = "it-refresh-alice-1-" + runId;
        String aliceRefresh2 = "it-refresh-alice-2-" + runId;
        String bobRefresh = "it-refresh-bob-1-" + runId;
        saveAuthorization(authorizationService, aliceAuth1, alice, aliceRefresh1);
        saveAuthorization(authorizationService, aliceAuth2, alice, aliceRefresh2);
        saveAuthorization(authorizationService, bobAuth, bob, bobRefresh);
        assertEquals(3, countAuthorizations());

        // Новый экземпляр сервиса (как после рестарта): отзыв идёт по БД, а не по in-memory индексу.
        RevokingJdbcAuthorizationService restarted =
                new RevokingJdbcAuthorizationService(jdbcTemplate, new JdbcRegisteredClientRepository(jdbcTemplate));

        int revoked = restarted.revokeAllForPrincipal(alice);

        assertEquals(2, revoked);
        assertNull(restarted.findById(aliceAuth1));
        assertNull(restarted.findById(aliceAuth2));
        assertNull(restarted.findByToken(aliceRefresh1, OAuth2TokenType.REFRESH_TOKEN),
                "старый refresh-токен Alice не должен находиться после отзыва");
        assertNull(restarted.findByToken(aliceRefresh2, OAuth2TokenType.REFRESH_TOKEN));
        assertNull(restarted.findByToken("it-access-" + aliceAuth1, OAuth2TokenType.ACCESS_TOKEN));
        assertEquals(0, countAuthorizations(alice));

        // Токены другого пользователя не затронуты.
        assertEquals(1, countAuthorizations(bob));
        OAuth2Authorization bobAuthorization = restarted.findById(bobAuth);
        assertNotNull(bobAuthorization, "авторизация Bob должна остаться");
        assertEquals(bob, bobAuthorization.getPrincipalName());
        OAuth2Authorization bobByRefresh =
                restarted.findByToken(bobRefresh, OAuth2TokenType.REFRESH_TOKEN);
        assertNotNull(bobByRefresh, "refresh-токен Bob должен остаться рабочим");
        assertEquals(bobAuth, bobByRefresh.getId());

        // Повторный/неизвестный пользователь — no-op, Bob всё ещё на месте.
        assertEquals(0, restarted.revokeAllForPrincipal(alice));
        assertEquals(0, restarted.revokeAllForPrincipal("oauth2-it-unknown-" + runId));
        assertNotNull(restarted.findByToken(bobRefresh, OAuth2TokenType.REFRESH_TOKEN));
        assertEquals(1, countAuthorizations());
    }

    private void saveAuthorization(RevokingJdbcAuthorizationService service, String authorizationId,
                                   String principal, String refreshTokenValue) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        OAuth2Authorization authorization = OAuth2Authorization.withRegisteredClient(registeredClient)
                .id(authorizationId)
                .principalName(principal)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizedScopes(Set.of(OidcScopes.OPENID, OidcScopes.PROFILE))
                .token(new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "it-access-" + authorizationId,
                                now, now.plus(Duration.ofMinutes(15)), Set.of(OidcScopes.OPENID, OidcScopes.PROFILE)),
                        metadata -> metadata.put(OAuth2Authorization.Token.CLAIMS_METADATA_NAME, customClaims(principal)))
                .refreshToken(new OAuth2RefreshToken(refreshTokenValue, now, now.plus(Duration.ofHours(8))))
                .build();
        service.save(authorization);
    }

    /**
     * Воспроизводит форму claims, которую tokenCustomizer кладёт в токены (uid — Long),
     * и unmodifiable-обёртки, которые использует Spring Authorization Server.
     */
    private static Map<String, Object> customClaims(String principal) {
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", principal);
        claims.put("uid", 78L);
        claims.put("preferred_username", principal);
        claims.put("roles", List.of("USER"));
        return Collections.unmodifiableMap(claims);
    }

    private void assertClient(RegisteredClient client, String expectedInternalId, String expectedRedirectUri,
                              String rawSecret) {
        assertEquals(expectedInternalId, client.getId());
        assertEquals(Set.of(ClientAuthenticationMethod.CLIENT_SECRET_BASIC), client.getClientAuthenticationMethods());
        assertEquals(Set.of(AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN),
                client.getAuthorizationGrantTypes());
        assertEquals(Set.of(expectedRedirectUri), client.getRedirectUris());
        assertEquals(Set.of("http://localhost:8080/"), client.getPostLogoutRedirectUris());
        assertEquals(Set.of(OidcScopes.OPENID, OidcScopes.PROFILE), client.getScopes());
        assertTrue(client.getClientSettings().isRequireProofKey());
        assertFalse(client.getClientSettings().isRequireAuthorizationConsent());
        assertEquals(Duration.ofMinutes(15), client.getTokenSettings().getAccessTokenTimeToLive());
        assertEquals(Duration.ofHours(8), client.getTokenSettings().getRefreshTokenTimeToLive());
        assertFalse(client.getTokenSettings().isReuseRefreshTokens());
        assertTrue(PASSWORD_ENCODER.matches(rawSecret, client.getClientSecret()));
        assertFalse(client.getClientSecret().contains(rawSecret));
    }

    private int countClients(String targetClientId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM oauth2_registered_client WHERE client_id = ?", Integer.class, targetClientId);
        return count == null ? 0 : count;
    }

    private int countAuthorizations() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM oauth2_authorization WHERE registered_client_id = ?",
                Integer.class, registeredClientId);
        return count == null ? 0 : count;
    }

    private int countAuthorizations(String principal) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM oauth2_authorization WHERE registered_client_id = ? AND principal_name = ?",
                Integer.class, registeredClientId, principal);
        return count == null ? 0 : count;
    }

    /**
     * Удаляет только строки, созданные этим тестом (уникальные client_id с суффиксом runId).
     * Клиент pastebin-web и пользователь n1kita не затрагиваются.
     */
    private void cleanupTestRows() {
        jdbcTemplate.update("DELETE FROM oauth2_authorization WHERE registered_client_id IN "
                + "(SELECT id FROM oauth2_registered_client WHERE client_id IN (?, ?))", clientId, seededClientId);
        jdbcTemplate.update("DELETE FROM oauth2_authorization_consent WHERE registered_client_id IN "
                + "(SELECT id FROM oauth2_registered_client WHERE client_id IN (?, ?))", clientId, seededClientId);
        jdbcTemplate.update("DELETE FROM oauth2_registered_client WHERE client_id IN (?, ?)", clientId, seededClientId);
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }
}
