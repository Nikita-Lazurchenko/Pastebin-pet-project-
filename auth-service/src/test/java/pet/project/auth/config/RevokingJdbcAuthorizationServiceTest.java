package pet.project.auth.config;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Юнит-тесты обёртки над JdbcOAuth2AuthorizationService: CRUD делегируется стандартной
 * JDBC-реализации, а отзыв всех авторизаций пользователя — это DELETE по principal_name
 * (реальная работа с PostgreSQL проверяется в OAuth2JdbcPersistenceIntegrationTest).
 */
class RevokingJdbcAuthorizationServiceTest {

    @Test
    void revokeAllForPrincipalDeletesRowsByPrincipalName() {
        JdbcOperations jdbcOperations = mock(JdbcOperations.class);
        JdbcOAuth2AuthorizationService delegate = mock(JdbcOAuth2AuthorizationService.class);
        when(jdbcOperations.update(anyString(), eq("alice"))).thenReturn(2);
        RevokingJdbcAuthorizationService service = new RevokingJdbcAuthorizationService(jdbcOperations, delegate);

        int revoked = service.revokeAllForPrincipal("alice");

        assertEquals(2, revoked);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcOperations).update(sql.capture(), eq("alice"));
        assertEquals("DELETE FROM oauth2_authorization WHERE principal_name = ?", sql.getValue());
        verifyNoInteractions(delegate);
    }

    @Test
    void nullBlankAndUnknownPrincipalAreNoOp() {
        JdbcOperations jdbcOperations = mock(JdbcOperations.class);
        JdbcOAuth2AuthorizationService delegate = mock(JdbcOAuth2AuthorizationService.class);
        RevokingJdbcAuthorizationService service = new RevokingJdbcAuthorizationService(jdbcOperations, delegate);

        assertEquals(0, service.revokeAllForPrincipal(null));
        assertEquals(0, service.revokeAllForPrincipal(""));
        assertEquals(0, service.revokeAllForPrincipal("   "));
        verifyNoInteractions(jdbcOperations, delegate);
    }

    @Test
    void delegatesCrudOperationsToJdbcAuthorizationService() {
        JdbcOperations jdbcOperations = mock(JdbcOperations.class);
        JdbcOAuth2AuthorizationService delegate = mock(JdbcOAuth2AuthorizationService.class);
        RevokingJdbcAuthorizationService service = new RevokingJdbcAuthorizationService(jdbcOperations, delegate);
        OAuth2Authorization authorization = mock(OAuth2Authorization.class);
        OAuth2Authorization found = mock(OAuth2Authorization.class);
        when(delegate.findById("a1")).thenReturn(found);
        when(delegate.findByToken("refresh-token", OAuth2TokenType.REFRESH_TOKEN)).thenReturn(found);

        service.save(authorization);
        assertEquals(found, service.findById("a1"));
        assertEquals(found, service.findByToken("refresh-token", OAuth2TokenType.REFRESH_TOKEN));
        service.remove(authorization);

        verify(delegate).save(authorization);
        verify(delegate).findById("a1");
        verify(delegate).findByToken("refresh-token", OAuth2TokenType.REFRESH_TOKEN);
        verify(delegate).remove(authorization);
        verifyNoInteractions(jdbcOperations);
    }

    /**
     * Регрессия: tokenCustomizer добавляет uid как Long; metadata.token.claims с таким claim
     * должна переживать сериализацию/десериализацию кастомным маппером (штатный маппер SAS
     * отклоняет java.lang.Long и ломает refresh/userinfo).
     */
    @Test
    void authorizationJsonMapperRoundTripsNumericCustomClaims() {
        JsonMapper mapper = RevokingJdbcAuthorizationService.authorizationJsonMapper();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", "alice");
        claims.put("uid", 78L);
        claims.put("roles", List.of("USER"));
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("metadata.token.claims", java.util.Collections.unmodifiableMap(claims));
        metadata.put("metadata.token.invalidated", false);

        String json = mapper.writeValueAsString(metadata);
        Map<String, Object> restored = mapper.readValue(json, new TypeReference<Map<String, Object>>() {
        });

        @SuppressWarnings("unchecked")
        Map<String, Object> restoredClaims = (Map<String, Object>) restored.get("metadata.token.claims");
        assertNotNull(restoredClaims);
        assertEquals("alice", restoredClaims.get("sub"));
        assertEquals(78L, restoredClaims.get("uid"));
        assertTrue(restoredClaims.get("uid") instanceof Long);
        assertEquals(List.of("USER"), restoredClaims.get("roles"));
        assertEquals(false, restored.get("metadata.token.invalidated"));
    }
}
