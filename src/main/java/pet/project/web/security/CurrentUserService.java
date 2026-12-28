package pet.project.web.security;

import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

@Component
public class CurrentUserService {
    public Long id(OidcUser user) {
        Number value = user.getClaim("uid");
        if (value == null) {
            throw new IllegalStateException("OIDC token does not contain uid claim");
        }
        return value.longValue();
    }

    public String username(OidcUser user) {
        String preferred = user.getClaim("preferred_username");
        return preferred != null ? preferred : user.getPreferredUsername();
    }

    public String email(OidcUser user) {
        String email = user.getClaim("email");
        return email != null ? email : user.getEmail();
    }

    public List<String> roles(OidcUser user) {
        Object claim = user.getClaim("roles");
        if (claim instanceof Collection<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
