package pet.project.web.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientProperties;
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientPropertiesMapper;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client registrations are configured with explicit endpoints so the BFF can start without
 * contacting auth-service. OIDC RP-Initiated Logout still needs the end-session endpoint in the
 * provider configuration metadata; normally it comes from issuer discovery.
 */
@Configuration(proxyBeanMethods = false)
public class OAuth2ClientConfig {

    @Bean
    public ClientRegistrationRepository clientRegistrationRepository(
            OAuth2ClientProperties properties,
            @Value("${auth-service.url:http://localhost:9000}") String authServiceUrl) {
        Map<String, ClientRegistration> registrations =
                new OAuth2ClientPropertiesMapper(properties).asClientRegistrations();
        Map<String, ClientRegistration> configured = new LinkedHashMap<>();
        registrations.forEach((registrationId, registration) -> {
            Map<String, Object> metadata =
                    new LinkedHashMap<>(registration.getProviderDetails().getConfigurationMetadata());
            metadata.putIfAbsent("issuer", authServiceUrl);
            metadata.putIfAbsent("end_session_endpoint", authServiceUrl + "/connect/logout");
            ClientRegistration withLogout = ClientRegistration.withClientRegistration(registration)
                    .providerConfigurationMetadata(metadata)
                    .build();
            configured.put(registrationId, withLogout);
        });
        return new InMemoryClientRegistrationRepository(configured);
    }
}
