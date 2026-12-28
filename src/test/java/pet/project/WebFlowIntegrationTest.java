package pet.project;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.oauth2.core.oidc.user.OidcUserAuthority;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.web.http.CookieSerializer;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import pet.project.web.client.AuthApiResult;
import pet.project.web.client.AuthServiceClient;
import pet.project.web.client.PasteCreateResult;
import pet.project.web.client.PasteFetchOutcome;
import pet.project.web.client.PasteFetchResult;
import pet.project.web.client.PasteServiceClient;
import pet.project.web.dto.PasteForm;
import pet.project.web.dto.PasteView;
import pet.project.web.dto.UserRegistrationForm;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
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

@SpringBootTest
@AutoConfigureMockMvc
class WebFlowIntegrationTest {
    private static final AtomicLong NEXT_ID = new AtomicLong(100_000);

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    @SuppressWarnings("rawtypes")
    private SessionRepository sessionRepository;
    @MockitoBean
    private AuthServiceClient authServiceClient;
    @MockitoBean
    private PasteServiceClient pasteServiceClient;

    private final List<String> sessionIds = new ArrayList<>();

    @AfterEach
    void cleanSessions() {
        for (String sessionId : sessionIds) {
            sessionRepository.deleteById(sessionId);
        }
        sessionIds.clear();
    }

    @Test
    @DisplayName("Страницы входа, регистрации, восстановления и сброса пароля доступны без аутентификации")
    void publicPagesRender() throws Exception {
        mockMvc.perform(get("/login")).andExpect(status().isOk()).andExpect(view().name("login"))
                .andExpect(content().string(containsString("/oauth2/authorization/pastebin")));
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

        when(authServiceClient.register(org.mockito.ArgumentMatchers.argThat(dto -> dto != null && "alice".equals(dto.getUsername()))))
                .thenReturn(new AuthApiResult(400, "{\"field\":\"username\",\"message\":\"Этот username уже занят\"}"));
        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "Test").param("lastname", "User").param("username", "alice")
                        .param("email", "alice2@example.com").param("password", "secret123"))
                .andExpect(status().isOk()).andExpect(view().name("registration"))
                .andExpect(model().attributeHasFieldErrors("user", "username"));
    }

    @Test
    @DisplayName("BFF проксирует запрос сброса пароля и проверяет подтверждение нового пароля")
    void passwordResetProxyFlow() throws Exception {
        when(authServiceClient.forgotPassword("alice")).thenReturn(new AuthApiResult(202, "{}"));
        mockMvc.perform(post("/forgot-password").with(csrf()).param("identifier", "alice"))
                .andExpect(status().isOk()).andExpect(view().name("forgot-password"))
                .andExpect(content().string(containsString("Если аккаунт существует")));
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
        OidcTestUser user = new OidcTestUser("logout");

        var result = mockMvc.perform(post("/logout").with(user.session()).with(csrf()))
                .andExpect(status().is3xxRedirection()).andReturn();
        String redirect = result.getResponse().getRedirectedUrl();
        assertNotNull(redirect);
        assertTrue(redirect.startsWith("http://localhost:9000/connect/logout?"), redirect);
        assertTrue(redirect.contains("id_token_hint=mock-id-token-" + user.id), redirect);
        assertTrue(redirect.contains("post_logout_redirect_uri=http://localhost/"), redirect);
    }

    @Test
    @DisplayName("Главная загружает списки паст через paste-service")
    void homeLoadsPasteListsForOidcUser() throws Exception {
        OidcTestUser user = new OidcTestUser("home");
        PasteView authorPaste = PasteView.builder()
                .hash("author-paste").title("Author paste").category("Code").createdAtRelative("1 hour ago").build();
        PasteView publicPaste = PasteView.builder()
                .hash("public-paste").title("Public paste").category("Code")
                .createdAtRelative("2 hours ago").username("bob").build();
        when(pasteServiceClient.getAuthorPastes(user.id, 0, 5)).thenReturn(List.of(authorPaste));
        when(pasteServiceClient.getPublicPastes(0, 5)).thenReturn(List.of(publicPaste));

        mockMvc.perform(get("/").with(user.session()))
                .andExpect(status().isOk()).andExpect(view().name("home"))
                .andExpect(content().string(containsString("Author paste")))
                .andExpect(content().string(containsString("Public paste")))
                .andExpect(content().string(containsString("Author: bob")));

        verify(pasteServiceClient).getAuthorPastes(user.id, 0, 5);
        verify(pasteServiceClient).getPublicPastes(0, 5);
    }

    @Test
    @DisplayName("Создание пасты передаёт данные и OIDC-пользователя в paste-service")
    void createPasteDelegatesToPasteService() throws Exception {
        OidcTestUser user = new OidcTestUser("author");
        when(pasteServiceClient.createPaste(any(PasteForm.class), eq(user.id), eq(user.username)))
                .thenReturn(PasteCreateResult.success("created-hash"));

        mockMvc.perform(post("/").with(csrf()).with(user.session())
                        .param("title", "Created title").param("paste", "hello text")
                        .param("category", "Code").param("tag", "#java #spring")
                        .param("expiration", "1 Day").param("access", "Public"))
                .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/created-hash"));

        ArgumentCaptor<PasteForm> captor = ArgumentCaptor.forClass(PasteForm.class);
        verify(pasteServiceClient).createPaste(captor.capture(), eq(user.id), eq(user.username));
        assertEquals("Created title", captor.getValue().getTitle());
        assertEquals("hello text", captor.getValue().getPaste());
        assertEquals("Code", captor.getValue().getCategory());
        assertEquals("#java #spring", captor.getValue().getTag());
    }

    @Test
    @DisplayName("Ошибки формы пасты не отправляются в paste-service")
    void createPasteValidationRejectsInvalidForm() throws Exception {
        OidcTestUser user = new OidcTestUser("invalid");

        mockMvc.perform(post("/").with(csrf()).with(user.session())
                        .param("title", "").param("paste", "").param("category", "Unknown")
                        .param("tag", " ").param("expiration", "Forever").param("access", "Secret"))
                .andExpect(status().isOk()).andExpect(view().name("home"))
                .andExpect(model().attributeHasFieldErrors(
                        "pasteCreation", "paste", "title", "category", "expiration", "access"));

        verify(pasteServiceClient, never()).createPaste(any(PasteForm.class), anyLong(), anyString());
    }

    @Test
    @DisplayName("Ошибка paste-service при создании показывается на форме")
    void createPasteFailureShowsError() throws Exception {
        OidcTestUser user = new OidcTestUser("create-failure");
        when(pasteServiceClient.createPaste(any(PasteForm.class), eq(user.id), eq(user.username)))
                .thenReturn(PasteCreateResult.failure());

        mockMvc.perform(post("/").with(csrf()).with(user.session())
                        .param("title", "Title").param("paste", "text").param("category", "Code")
                        .param("tag", "#java").param("expiration", "1 Day").param("access", "Public"))
                .andExpect(status().isOk()).andExpect(view().name("home"))
                .andExpect(content().string(containsString("Не удалось сохранить пасту")));
    }

    @Test
    @DisplayName("Публичная паста отображается данными из paste-service")
    void publicPasteViewIsRendered() throws Exception {
        OidcTestUser viewer = new OidcTestUser("viewer");
        String hash = "publicHash123";
        PasteView view = PasteView.builder()
                .hash(hash).title("Public title").paste("Public content").category("Code")
                .tag("#java").expiration("1 Day").createdAtRelative("1 min ago")
                .access("Public").twoFactorAuthentication(false).views("1")
                .userId(1L).username("author").build();
        when(pasteServiceClient.findPaste(hash, viewer.id)).thenReturn(PasteFetchResult.success(view));

        mockMvc.perform(get("/" + hash).with(viewer.session()))
                .andExpect(status().isOk()).andExpect(view().name("show-paste"))
                .andExpect(content().string(containsString("Public title")))
                .andExpect(content().string(containsString("Public content")))
                .andExpect(content().string(containsString("1 views")));
    }

    @Test
    @DisplayName("Приватная паста перенаправляет на страницу запрета")
    void privatePasteRedirects() throws Exception {
        OidcTestUser user = new OidcTestUser("private-viewer");
        String hash = "privateHash123";
        when(pasteServiceClient.findPaste(hash, user.id))
                .thenReturn(PasteFetchResult.of(PasteFetchOutcome.PRIVATE_PASTE));

        mockMvc.perform(get("/" + hash).with(user.session()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/private-paste"));
    }

    @Test
    @DisplayName("UNLISTED-паста запрашивает отправку ссылки через paste-service")
    void unlistedPasteSendsAccessLink() throws Exception {
        OidcTestUser user = new OidcTestUser("unlisted-viewer");
        String hash = "unlistedHash123";
        when(pasteServiceClient.findPaste(hash, user.id))
                .thenReturn(PasteFetchResult.of(PasteFetchOutcome.TWO_FACTOR_REQUIRED));
        when(pasteServiceClient.sendAccessLink(hash, user.email)).thenReturn(true);

        mockMvc.perform(get("/" + hash).with(user.session()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/two-factor-sent"));

        verify(pasteServiceClient).sendAccessLink(hash, user.email);
    }

    @Test
    @DisplayName("Ошибка отправки ссылки показывает сообщение на странице 2FA")
    void unlistedPasteAccessLinkFailureRedirectsWithError() throws Exception {
        OidcTestUser user = new OidcTestUser("unlisted-failure");
        String hash = "unlistedHash456";
        when(pasteServiceClient.findPaste(hash, user.id))
                .thenReturn(PasteFetchResult.of(PasteFetchOutcome.TWO_FACTOR_REQUIRED));
        when(pasteServiceClient.sendAccessLink(hash, user.email)).thenReturn(false);

        mockMvc.perform(get("/" + hash).with(user.session()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/two-factor-sent?error=true"));
    }

    @Test
    @DisplayName("Проверка 2FA через paste-service показывает пасту")
    void twoFactorVerificationDisplaysPaste() throws Exception {
        OidcTestUser user = new OidcTestUser("two-factor");
        String hash = "unlistedHash789";
        PasteView view = PasteView.builder()
                .hash(hash).title("Unlisted title").paste("Unlisted content").category("Code")
                .tag("#secret").expiration("1 Hour").createdAtRelative("1 min ago")
                .access("Unlisted").twoFactorAuthentication(true).views("1")
                .userId(1L).username("author").build();
        when(pasteServiceClient.verifyTwoFactor(hash, "token-123", user.email, user.id))
                .thenReturn(PasteFetchResult.success(view));

        mockMvc.perform(get("/" + hash + "/2fa/token-123").with(user.session()))
                .andExpect(status().isOk()).andExpect(view().name("show-paste"))
                .andExpect(content().string(containsString("Unlisted content")));
    }

    @Test
    @DisplayName("Неверный 2FA-токен перенаправляет на страницу ошибки")
    void invalidTwoFactorRedirects() throws Exception {
        OidcTestUser user = new OidcTestUser("invalid-two-factor");
        String hash = "unlistedHash000";
        when(pasteServiceClient.verifyTwoFactor(hash, "wrong", user.email, user.id))
                .thenReturn(PasteFetchResult.of(PasteFetchOutcome.INVALID_TWO_FACTOR));

        mockMvc.perform(get("/" + hash + "/2fa/wrong").with(user.session()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/2fa/wrong-two-factor-hash"));
    }

    @Test
    @DisplayName("Отсутствующая паста и недоступный paste-service дают 404 и 503")
    void missingPasteAndUnavailableServiceStatuses() throws Exception {
        OidcTestUser user = new OidcTestUser("statuses");
        when(pasteServiceClient.findPaste("missingHash", user.id))
                .thenReturn(PasteFetchResult.of(PasteFetchOutcome.NOT_FOUND));
        when(pasteServiceClient.findPaste("unavailableHash", user.id))
                .thenReturn(PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE));

        mockMvc.perform(get("/missingHash").with(user.session())).andExpect(status().isNotFound());
        mockMvc.perform(get("/unavailableHash").with(user.session())).andExpect(status().isServiceUnavailable());
    }

    private String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private final class OidcTestUser {
        private final long id;
        private final String username;
        private final String email;

        private OidcTestUser(String prefix) {
            this.id = NEXT_ID.incrementAndGet();
            this.username = unique(prefix);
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
