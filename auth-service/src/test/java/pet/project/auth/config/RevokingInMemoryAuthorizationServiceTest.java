package pet.project.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.server.authorization.InMemoryOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RevokingInMemoryAuthorizationServiceTest {

    @Test
    void revokesAllAuthorizationsOfPrincipal() {
        InMemoryOAuth2AuthorizationService delegate = mock(InMemoryOAuth2AuthorizationService.class);
        OAuth2Authorization first = authorization("a1", "alice");
        OAuth2Authorization second = authorization("a2", "alice");
        OAuth2Authorization other = authorization("b1", "bob");
        when(delegate.findById("a1")).thenReturn(first);
        when(delegate.findById("a2")).thenReturn(second);
        RevokingInMemoryAuthorizationService service = new RevokingInMemoryAuthorizationService(delegate);
        service.save(first);
        service.save(second);
        service.save(other);

        int revoked = service.revokeAllForPrincipal("alice");

        assertEquals(2, revoked);
        verify(delegate).remove(first);
        verify(delegate).remove(second);
        verify(delegate, never()).remove(other);
        assertEquals(0, service.revokeAllForPrincipal("alice"));
    }

    @Test
    void removeDropsOnlyOneAuthorizationAndUnknownPrincipalIsNoOp() {
        InMemoryOAuth2AuthorizationService delegate = mock(InMemoryOAuth2AuthorizationService.class);
        OAuth2Authorization first = authorization("a1", "alice");
        OAuth2Authorization second = authorization("a2", "alice");
        when(delegate.findById("a2")).thenReturn(second);
        RevokingInMemoryAuthorizationService service = new RevokingInMemoryAuthorizationService(delegate);
        service.save(first);
        service.save(second);

        service.remove(first);

        assertEquals(1, service.revokeAllForPrincipal("alice"));
        verify(delegate, times(1)).remove(first);
        verify(delegate).remove(second);
        assertEquals(0, service.revokeAllForPrincipal("unknown"));
    }

    private OAuth2Authorization authorization(String id, String principal) {
        OAuth2Authorization authorization = mock(OAuth2Authorization.class);
        when(authorization.getId()).thenReturn(id);
        when(authorization.getPrincipalName()).thenReturn(principal);
        return authorization;
    }
}
