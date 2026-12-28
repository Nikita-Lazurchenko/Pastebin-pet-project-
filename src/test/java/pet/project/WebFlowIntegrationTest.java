package pet.project;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pet.project.web.dto.UserRegistrationForm;
import pet.project.notification.EmailSender;
import pet.project.web.client.AuthApiResult;
import pet.project.web.client.AuthServiceClient;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = {
        "spring.storage.type=local",
        "spring.storage.local_drive.path=build/test-storage/",
        "spring.application.url=http://localhost:8080"
})
@AutoConfigureMockMvc
class WebFlowIntegrationTest {
    private static final AtomicLong NEXT_AUTHOR_ID = new AtomicLong(100_000);
    private static final Pattern TOKEN_PATTERN = Pattern.compile("/2fa/([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    @SuppressWarnings("rawtypes")
    private SessionRepository sessionRepository;
    @MockitoBean
    private EmailSender emailSender;
    @MockitoBean
    private AuthServiceClient authServiceClient;

    private final List<String> redisKeys = new ArrayList<>();
    private final List<Long> authorIds = new ArrayList<>();
    private final List<String> files = new ArrayList<>();
    private final List<String> sessionIds = new ArrayList<>();

    @AfterEach
    void cleanTestData() {
        if (!redisKeys.isEmpty()) redis.delete(redisKeys);
        for (Long id : authorIds) jdbcTemplate.update("DELETE FROM pastebin.pastes WHERE author_id = ?", id);
        for (String hash : files) {
            try { Files.deleteIfExists(Path.of("build", "test-storage", hash + ".txt")); }
            catch (IOException ignored) { }
        }
        for (String sessionId : sessionIds) sessionRepository.deleteById(sessionId);
        redisKeys.clear(); authorIds.clear(); files.clear(); sessionIds.clear();
    }

    @Test
    @DisplayName("Страницы входа, регистрации, восстановления и сброса пароля доступны без аутентификации")
    void publicPagesRender() throws Exception {
        mockMvc.perform(get("/login")).andExpect(status().isOk()).andExpect(view().name("login"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/oauth2/authorization/pastebin")));
        mockMvc.perform(get("/registration")).andExpect(status().isOk()).andExpect(view().name("registration"));
        mockMvc.perform(get("/forgot-password")).andExpect(status().isOk()).andExpect(view().name("forgot-password"));
        mockMvc.perform(get("/reset-password").param("token", "abc"))
                .andExpect(status().isOk()).andExpect(view().name("reset-password"));
    }

    @Test
    @DisplayName("Регистрация валидирует поля локально и проксирует ошибки auth-service")
    void registrationValidationAndDuplicate() throws Exception {
        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "").param("lastname", "").param("username", "x")
                        .param("email", "wrong").param("password", "123"))
                .andExpect(status().isOk()).andExpect(view().name("registration"))
                .andExpect(model().attributeHasFieldErrors("user", "firstname", "lastname", "email", "password"));

        when(authServiceClient.register(any(UserRegistrationForm.class))).thenReturn(new AuthApiResult(201, "{\"id\":1}"));
        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "Test").param("lastname", "User").param("username", "alice")
                        .param("email", "alice@example.com").param("password", "secret123"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?registered=true"));

        when(authServiceClient.register(argThat(dto -> dto != null && "alice".equals(dto.getUsername()))))
                .thenReturn(new AuthApiResult(400, "{\"field\":\"username\",\"message\":\"Этот username уже занят\"}"));
        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "Test").param("lastname", "User").param("username", "alice")
                        .param("email", "alice2@example.com").param("password", "secret123"))
                .andExpect(status().isOk()).andExpect(view().name("registration"))
                .andExpect(model().attributeHasFieldErrors("user", "username"));
    }

    @Test
    @DisplayName("Публичная паста создаётся под OIDC-пользователем, открывается без текста в URL и считает просмотр")
    void publicPasteFlow() throws Exception {
        OidcTestUser author = new OidcTestUser(nextId(), unique("author"));
        OidcTestSession session = author.session();

        MvcResult created = createPaste(session, "Public review paste", "hello public paste", "Code", "#java #spring", "1 Day", "Public");
        String hash = locationHash(created);
        redisKeys.add("views:" + hash); files.add(hash);

        mockMvc.perform(get("/" + hash).with(session))
                .andExpect(status().isOk()).andExpect(view().name("show-paste"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Public review paste")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("hello public paste")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1 views")));
        mockMvc.perform(get("/" + unique("missing")).with(session)).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Приватная паста доступна владельцу, но не другому OIDC-пользователю")
    void privatePasteOnlyForOwner() throws Exception {
        OidcTestUser owner = new OidcTestUser(nextId(), unique("owner"));
        String hash = locationHash(createPaste(owner.session(), "Private review paste", "only owner text", "Code", "#private", "1 Day", "Private"));
        redisKeys.add("views:" + hash); files.add(hash);

        mockMvc.perform(get("/" + hash).with(owner.session()))
                .andExpect(status().isOk()).andExpect(view().name("show-paste"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("only owner text")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1 views")));

        OidcTestUser viewer = new OidcTestUser(nextId(), unique("viewer"));
        redis.delete("views:" + hash);
        mockMvc.perform(get("/" + hash).with(viewer.session()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/" + hash + "/private-paste"));
        assertEquals(null, redis.opsForValue().get("views:" + hash));
    }

    @Test
    @DisplayName("UNLISTED-паста отправляет ссылку на email из OIDC claims, токен одноразовый")
    void unlistedPasteTwoFactorUsesOidcEmail() throws Exception {
        when(emailSender.sendPasteAccessEmail(anyString(), anyString())).thenReturn(true);
        OidcTestUser user = new OidcTestUser(nextId(), unique("unlisted"));
        String hash = locationHash(createPaste(user.session(), "Unlisted review paste", "unlisted secret text", "Document", "#secret", "1 Hour", "Unlisted"));
        redisKeys.add("views:" + hash); files.add(hash);

        mockMvc.perform(get("/" + hash).with(user.session()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/" + hash + "/two-factor-sent"));

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendPasteAccessEmail(eq(user.email), linkCaptor.capture());
        Matcher matcher = TOKEN_PATTERN.matcher(linkCaptor.getValue());
        assertTrue(matcher.find());
        String token = matcher.group(1);
        assertEquals(null, redis.opsForValue().get("views:" + hash));

        mockMvc.perform(get("/" + hash + "/2fa/" + token).with(user.session()))
                .andExpect(status().isOk()).andExpect(view().name("show-paste"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("unlisted secret text")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1 views")));
        mockMvc.perform(get("/" + hash + "/2fa/" + token).with(user.session()))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/" + hash + "/2fa/wrong-two-factor-hash"));
    }

    @Test
    @DisplayName("BFF проксирует запрос сброса пароля и проверяет подтверждение нового пароля")
    void passwordResetProxyFlow() throws Exception {
        when(authServiceClient.forgotPassword("alice")).thenReturn(new AuthApiResult(202, "{}"));
        mockMvc.perform(post("/forgot-password").with(csrf()).param("identifier", "alice"))
                .andExpect(status().isOk()).andExpect(view().name("forgot-password"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Если аккаунт существует")));
        verify(authServiceClient).forgotPassword("alice");

        mockMvc.perform(post("/reset-password").with(csrf()).param("token", "tok")
                        .param("password", "newpass123").param("confirmPassword", "different123"))
                .andExpect(status().isOk()).andExpect(view().name("reset-password"))
                .andExpect(model().attributeExists("error"));

        when(authServiceClient.resetPassword("tok", "newpass123")).thenReturn(new AuthApiResult(204, null));
        mockMvc.perform(post("/reset-password").with(csrf()).param("token", "tok")
                        .param("password", "newpass123").param("confirmPassword", "newpass123"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?passwordReset=true"));
        verify(authServiceClient).resetPassword("tok", "newpass123");
    }

    @Test
    @DisplayName("Выход перенаправляет в auth-service на OIDC end-session")
    void logoutUsesOidcProvider() throws Exception {
        OidcTestUser user = new OidcTestUser(nextId(), unique("logout"));

        MvcResult result = mockMvc.perform(post("/logout").with(user.session()).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn();
        String redirect = result.getResponse().getRedirectedUrl();
        assertNotNull(redirect);
        assertTrue(redirect.startsWith("http://localhost:9000/connect/logout?"), redirect);
        assertTrue(redirect.contains("id_token_hint=" + "mock-id-token-" + user.id), redirect);
        assertTrue(redirect.contains("post_logout_redirect_uri=http://localhost/"), redirect);
    }

    private long nextId() {
        long id = NEXT_AUTHOR_ID.incrementAndGet();
        authorIds.add(id);
        return id;
    }

    private String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private MvcResult createPaste(OidcTestSession session, String title, String text, String category,
                                  String tags, String expiration, String access) throws Exception {
        return mockMvc.perform(post("/").with(csrf()).with(session)
                        .param("title", title).param("paste", text).param("category", category)
                        .param("tag", tags).param("expiration", expiration).param("access", access))
                .andExpect(status().is3xxRedirection()).andReturn();
    }

    private String locationHash(MvcResult result) {
        String location = result.getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertFalse(location.contains("?text="));
        return location.substring(1);
    }

    private final class OidcTestUser {
        private final long id;
        private final String username;
        private final String email;

        private OidcTestUser(long id, String username) {
            this.id = id;
            this.username = username;
            this.email = username + "@example.com";
        }

        OidcTestSession session() {
            Map<String, Object> claims = new HashMap<>();
            claims.put("iss", "http://localhost:9000");
            claims.put("sub", username);
            claims.put("aud", List.of("pastebin-web"));
            claims.put("uid", id);
            claims.put("preferred_username", username);
            claims.put("email", email);
            claims.put("roles", List.of("USER"));
            OidcIdToken token = new OidcIdToken("mock-id-token-" + id,
                    Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600), claims);
            OidcUser oidcUser = new DefaultOidcUser(List.of(new OidcUserAuthority(token)), token);
            OAuth2AuthenticationToken authentication = new OAuth2AuthenticationToken(
                    oidcUser, List.of(new SimpleGrantedAuthority("ROLE_USER")), "pastebin");
            Session session = (Session) sessionRepository.createSession();
            session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(authentication));
            sessionRepository.save(session);
            sessionIds.add(session.getId());
            return new OidcTestSession(session.getId());
        }
    }

    private final class OidcTestSession implements RequestPostProcessor {
        private final Cookie cookie;

        private OidcTestSession(String sessionId) {
            MockHttpServletRequest request = new MockHttpServletRequest();
            MockHttpServletResponse response = new MockHttpServletResponse();
            CookieSerializer serializer = new DefaultCookieSerializer();
            serializer.writeCookieValue(new CookieSerializer.CookieValue(request, response, sessionId));
            String header = response.getHeader("Set-Cookie");
            assertNotNull(header);
            int separator = header.indexOf(';');
            String value = header.substring("SESSION=".length(), separator < 0 ? header.length() : separator);
            this.cookie = new Cookie("SESSION", value);
        }

        @Override
        public MockHttpServletRequest postProcessRequest(MockHttpServletRequest request) {
            request.setCookies(cookie);
            return request;
        }
    }
}
