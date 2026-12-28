package pet.project.auth.config;

import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory хранилище авторизаций с индексом principal -> authorization id.
 * Позволяет отозвать все refresh/access-токены пользователя при сбросе пароля.
 * Для production заменить на JdbcOAuth2AuthorizationService с удалением по principal_name.
 */
public class RevokingInMemoryAuthorizationService implements OAuth2AuthorizationService {
    private final InMemoryOAuth2AuthorizationService delegate;
    private final ConcurrentHashMap<String, Set<String>> idsByPrincipal = new ConcurrentHashMap<>();

    public RevokingInMemoryAuthorizationService() {
        this(new InMemoryOAuth2AuthorizationService());
    }

    RevokingInMemoryAuthorizationService(InMemoryOAuth2AuthorizationService delegate) {
        this.delegate = delegate;
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        delegate.save(authorization);
        idsByPrincipal.computeIfAbsent(authorization.getPrincipalName(), key -> ConcurrentHashMap.newKeySet())
                .add(authorization.getId());
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        delegate.remove(authorization);
        Set<String> ids = idsByPrincipal.get(authorization.getPrincipalName());
        if (ids != null) {
            ids.remove(authorization.getId());
        }
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return delegate.findById(id);
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
        return delegate.findByToken(token, tokenType);
    }

    public int revokeAllForPrincipal(String principalName) {
        Set<String> ids = idsByPrincipal.remove(principalName);
        if (ids == null) {
            return 0;
        }
        int revoked = 0;
        for (String id : ids) {
            OAuth2Authorization authorization = delegate.findById(id);
            if (authorization != null) {
                delegate.remove(authorization);
                revoked++;
            }
        }
        return revoked;
    }
}
