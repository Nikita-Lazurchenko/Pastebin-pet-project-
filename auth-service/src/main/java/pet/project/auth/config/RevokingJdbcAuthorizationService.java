package pet.project.auth.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.jackson.SecurityJacksonModules;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.jsontype.BasicPolymorphicTypeValidator;

import java.util.List;

/**
 * Персистентное (PostgreSQL, таблица oauth2_authorization) хранилище OAuth2-авторизаций
 * с поддержкой отзыва всех авторизаций пользователя.
 *
 * <p>Делегирует CRUD стандартному {@link JdbcOAuth2AuthorizationService} Spring Authorization Server,
 * а {@link #revokeAllForPrincipal(String)} удаляет строки авторизаций пользователя по principal_name.
 * После удаления строки:
 * <ul>
 *     <li>refresh-токен и authorization code перестают находиться в хранилище и отклоняются
 *     (invalid_grant) — повторный refresh невозможен;</li>
 *     <li>записи других пользователей не затрагиваются (DELETE с условием по principal_name).</li>
 * </ul>
 *
 * <p>Имена таблиц в SQL не квалифицированы схемой: search_path=auth задаётся для соединений
 * HikariCP (spring.datasource.hikari.schema=auth), см. application.yml и V1__create_auth_schema.sql.</p>
 *
 * <p><b>Кастомные claims в metadata.token.claims.</b> {@code tokenCustomizer} добавляет в JWT
 * claim {@code uid} типа {@code Long} и {@code roles} типа {@code List.of(...)}
 * ({@code java.util.ImmutableCollections$List12}). Spring Authorization Server сохраняет claims
 * access/id-токена в колонку metadata с Jackson default typing, а штатный PolymorphicTypeValidator
 * SAS разрешает не все типы: {@code java.lang.Long} и {@code java.util.ImmutableCollections$*}
 * им запрещены. Без кастомного маппера чтение авторизации из БД падает с InvalidTypeIdException
 * (ломаются refresh и /userinfo). Поэтому JDBC-сервис настраивается на JsonMapper, собранный из
 * тех же SecurityJacksonModules, но с дополнительно разрешёнными java.lang.Long/java.lang.Integer
 * и java.util.ImmutableCollections$. Формат хранения при этом не меняется
 * (["java.lang.Long", 78], ["java.util.ImmutableCollections$List12", ["USER"]]) — уже записанные
 * строки читаются.</p>
 *
 * <p>Примечание: access-токены выпускаются в self-contained JWT-формате и проверяются
 * ресурс-серверами по подписи, не заглядывая в это хранилище; поэтому уже выданный access JWT
 * остаётся валидным до истечения своего TTL (15 минут). Отзыв немедленно убивает refresh-токены
 * и коды авторизации; для мгновенного отзыва access JWT ресурс-сервер должен проверять
 * хранилище/интроспекцию, что в текущей архитектуре не используется.</p>
 */
public class RevokingJdbcAuthorizationService implements OAuth2AuthorizationService {
    private static final Logger log = LoggerFactory.getLogger(RevokingJdbcAuthorizationService.class);

    static final String DELETE_BY_PRINCIPAL_SQL = "DELETE FROM oauth2_authorization WHERE principal_name = ?";

    private final JdbcOperations jdbcOperations;
    private final JdbcOAuth2AuthorizationService delegate;

    public RevokingJdbcAuthorizationService(
            JdbcOperations jdbcOperations,
            RegisteredClientRepository registeredClientRepository) {
        this(jdbcOperations, createDelegate(jdbcOperations, registeredClientRepository));
    }

    RevokingJdbcAuthorizationService(JdbcOperations jdbcOperations, JdbcOAuth2AuthorizationService delegate) {
        this.jdbcOperations = jdbcOperations;
        this.delegate = delegate;
    }

    private static JdbcOAuth2AuthorizationService createDelegate(
            JdbcOperations jdbcOperations,
            RegisteredClientRepository registeredClientRepository) {
        JdbcOAuth2AuthorizationService service =
                new JdbcOAuth2AuthorizationService(jdbcOperations, registeredClientRepository);
        JsonMapper jsonMapper = authorizationJsonMapper();
        service.setAuthorizationRowMapper(
                new JdbcOAuth2AuthorizationService.JsonMapperOAuth2AuthorizationRowMapper(
                        registeredClientRepository, jsonMapper));
        service.setAuthorizationParametersMapper(
                new JdbcOAuth2AuthorizationService.JsonMapperOAuth2AuthorizationParametersMapper(jsonMapper));
        return service;
    }

    /**
     * JsonMapper для metadata OAuth2Authorization: штатные SecurityJacksonModules плюс разрешение
     * типов кастомных claims, которые добавляет tokenCustomizer (uid = Long/Integer,
     * roles = List.of(...) -> java.util.ImmutableCollections$*).
     */
    static JsonMapper authorizationJsonMapper() {
        BasicPolymorphicTypeValidator.Builder typeValidator = BasicPolymorphicTypeValidator.builder()
                .allowIfSubType("java.lang.Long")
                .allowIfSubType("java.lang.Integer")
                .allowIfSubType("java.util.ImmutableCollections$");
        List<JacksonModule> modules = SecurityJacksonModules.getModules(
                JdbcOAuth2AuthorizationService.class.getClassLoader(), typeValidator);
        return JsonMapper.builder().addModules(modules).build();
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        delegate.save(authorization);
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        delegate.remove(authorization);
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return delegate.findById(id);
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
        return delegate.findByToken(token, tokenType);
    }

    /**
     * Удаляет все OAuth2-авторизации пользователя (access/refresh/id-токены и коды) из БД.
     * Вызывается при сбросе пароля.
     *
     * @param principalName username пользователя (значение principal_name в oauth2_authorization)
     * @return количество удалённых авторизаций
     */
    public int revokeAllForPrincipal(String principalName) {
        if (principalName == null || principalName.isBlank()) {
            return 0;
        }
        int revoked = jdbcOperations.update(DELETE_BY_PRINCIPAL_SQL, principalName);
        if (revoked > 0) {
            log.info("Revoked {} OAuth2 authorization(s) for principal '{}'", revoked, principalName);
        }
        return revoked;
    }
}
