package pet.project.auth.config;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.config.annotation.web.configuration.OAuth2AuthorizationServerConfiguration;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import pet.project.auth.domain.User;
import pet.project.auth.repository.UserRepository;

import java.nio.file.Path;
import java.util.List;

@Configuration
@EnableWebSecurity
public class AuthorizationServerConfig {

    @Bean
    @Order(1)
    public SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) throws Exception {
        OAuth2AuthorizationServerConfigurer authorizationServerConfigurer =
                new OAuth2AuthorizationServerConfigurer();
        http.securityMatcher(authorizationServerConfigurer.getEndpointsMatcher());
        http.with(authorizationServerConfigurer, authServer -> authServer.oidc(Customizer.withDefaults()));
        http.authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated());
        http.exceptionHandling(exceptions -> exceptions.defaultAuthenticationEntryPointFor(
                new LoginUrlAuthenticationEntryPoint("/login"),
                new MediaTypeRequestMatcher(MediaType.TEXT_HTML)));
        http.oauth2ResourceServer(resourceServer -> resourceServer.jwt(Customizer.withDefaults()));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain defaultSecurityFilterChain(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/api/auth/register", "/api/auth/password/**", "/login", "/error",
                                "/actuator/health", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .csrf(csrf -> csrf.ignoringRequestMatchers("/api/auth/**"))
                .formLogin(Customizer.withDefaults());
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationProvider authenticationProvider(UserDetailsService userDetailsService,
                                                         PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    /**
     * Registered clients хранятся в таблице oauth2_registered_client (схема auth).
     */
    @Bean
    public RegisteredClientRepository registeredClientRepository(JdbcTemplate jdbcTemplate) {
        return new JdbcRegisteredClientRepository(jdbcTemplate);
    }

    /**
     * Создаёт/обновляет default client pastebin-web из auth.client.* при старте.
     * Бин реализует InitializingBean, поэтому синхронизация выполняется до старта веб-сервера.
     */
    @Bean
    public RegisteredClientInitializer registeredClientInitializer(
            RegisteredClientRepository registeredClientRepository,
            PasswordEncoder passwordEncoder,
            @Value("${auth.client.id:pastebin-web}") String clientId,
            @Value("${auth.client.secret:pastebin-web-secret}") String clientSecret,
            @Value("${auth.client.redirect-uri:http://localhost:8080/login/oauth2/code/pastebin}") String redirectUri,
            @Value("${auth.client.post-logout-redirect-uri:http://localhost:8080/}") String postLogoutRedirectUri) {
        return new RegisteredClientInitializer(registeredClientRepository, passwordEncoder,
                clientId, clientSecret, redirectUri, postLogoutRedirectUri);
    }

    /**
     * Персистентные OAuth2-авторизации (таблица oauth2_authorization) с отзывом по пользователю.
     */
    @Bean
    public RevokingJdbcAuthorizationService authorizationService(
            JdbcTemplate jdbcTemplate,
            RegisteredClientRepository registeredClientRepository) {
        return new RevokingJdbcAuthorizationService(jdbcTemplate, registeredClientRepository);
    }

    /**
     * Согласия пользователей (таблица oauth2_authorization_consent; при requireAuthorizationConsent=false
     * фактически не запрашиваются, но хранилище персистентное и готово к включению consent).
     */
    @Bean
    public OAuth2AuthorizationConsentService authorizationConsentService(
            JdbcTemplate jdbcTemplate,
            RegisteredClientRepository registeredClientRepository) {
        return new JdbcOAuth2AuthorizationConsentService(jdbcTemplate, registeredClientRepository);
    }

    /**
     * Постоянный RSA-ключ подписи JWT. Генерируется один раз и хранится в PKCS12-keystore;
     * при следующих стартах загружается тот же ключ (и тот же kid).
     */
    @Bean
    public PersistentRsaKeyStore rsaKeyStore(
            @Value("${auth.jwk.keystore-path:./data/auth-jwk.p12}") String keystorePath,
            @Value("${auth.jwk.keystore-password:pastebin-auth-dev-keystore}") String keystorePassword,
            @Value("${auth.jwk.key-alias:auth-jwk}") String keyAlias) {
        return PersistentRsaKeyStore.loadOrCreate(Path.of(keystorePath), keystorePassword.toCharArray(), keyAlias);
    }

    @Bean
    public JWKSource<SecurityContext> jwkSource(PersistentRsaKeyStore rsaKeyStore) {
        return new ImmutableJWKSet<>(new JWKSet(rsaKeyStore.rsaKey()));
    }

    @Bean
    public JwtDecoder jwtDecoder(JWKSource<SecurityContext> jwkSource) {
        return OAuth2AuthorizationServerConfiguration.jwtDecoder(jwkSource);
    }

    @Bean
    public JwtEncoder jwtEncoder(JWKSource<SecurityContext> jwkSource) {
        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    public AuthorizationServerSettings authorizationServerSettings(
            @Value("${auth.issuer:http://localhost:9000}") String issuer) {
        return AuthorizationServerSettings.builder().issuer(issuer).build();
    }

    @Bean
    public OAuth2TokenCustomizer<JwtEncodingContext> tokenCustomizer(UserRepository userRepository) {
        return context -> {
            OAuth2TokenType tokenType = context.getTokenType();
            boolean isAccessToken = OAuth2TokenType.ACCESS_TOKEN.equals(tokenType);
            boolean isIdToken = OidcParameterNames.ID_TOKEN.equals(tokenType.getValue());
            if (!isAccessToken && !isIdToken) {
                return;
            }
            Authentication principal = context.getPrincipal();
            User user = userRepository.findByUsername(principal.getName()).orElse(null);
            if (user == null) {
                return;
            }
            List<String> roles = List.of(user.getRole().name());
            context.getClaims()
                    .claim("uid", user.getId())
                    .claim("preferred_username", user.getUsername())
                    .claim("email", user.getEmail())
                    .claim("roles", roles);
        };
    }
}
