package pet.project;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import pet.project.notification.EmailSender;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest(properties = {
        "spring.storage.local_drive.path=build/test-storage/",
        "spring.application.url=http://localhost:8080"
})
@AutoConfigureMockMvc
class WebFlowIntegrationTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("/2fa/([A-Za-z0-9_-]+)");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private EmailSender emailSender;

    private final List<String> redisKeysToClean = new ArrayList<>();
    private final List<String> usernamesToClean = new ArrayList<>();
    private final List<String> filesToClean = new ArrayList<>();

    @AfterEach
    void cleanTestData() {
        if (!redisKeysToClean.isEmpty()) {
            redis.delete(redisKeysToClean);
        }
        for (String username : usernamesToClean) {
            jdbcTemplate.update("DELETE FROM pastebin.pastes WHERE user_id IN (SELECT id FROM pastebin.users WHERE username = ?)", username);
            jdbcTemplate.update("DELETE FROM pastebin.users WHERE username = ?", username);
        }
        redisKeysToClean.clear();
        usernamesToClean.clear();
        for (String hash : filesToClean) {
            try {
                Files.deleteIfExists(Path.of("build", "test-storage", hash + ".txt"));
            } catch (IOException ignored) {
                // build/ — временный каталог, он игнорируется Git.
            }
        }
        filesToClean.clear();
    }

    @Test
    @DisplayName("Публичные страницы входа, регистрации и кастомная OTT-страница рендерятся")
    void publicPagesRender() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(view().name("login"));

        mockMvc.perform(get("/registration"))
                .andExpect(status().isOk())
                .andExpect(view().name("registration"));

        mockMvc.perform(get("/login/forgot-password"))
                .andExpect(status().isOk())
                .andExpect(view().name("forgot-password"));

        mockMvc.perform(get("/login/ott").param("sent", "true"))
                .andExpect(status().isOk())
                .andExpect(view().name("ott-login"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Если аккаунт с таким username существует")));

        mockMvc.perform(get("/login/ott").param("token", "test-token"))
                .andExpect(status().isOk())
                .andExpect(view().name("ott-login"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"ottTokenForm\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("value=\"test-token\"")));
    }

    @Test
    @DisplayName("Регистрация валидирует поля и не падает на дубликате username")
    void registrationValidationAndDuplicate() throws Exception {
        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "")
                        .param("lastname", "")
                        .param("username", "x")
                        .param("email", "wrong")
                        .param("password", "123"))
                .andExpect(status().isOk())
                .andExpect(view().name("registration"))
                .andExpect(model().attributeHasFieldErrors("user", "firstname", "lastname", "username", "email", "password"));

        String username = unique("user");
        String email = username + "@example.com";
        register(username, email, "secret123");

        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "Second")
                        .param("lastname", "User")
                        .param("username", username)
                        .param("email", "another-" + email)
                        .param("password", "secret123"))
                .andExpect(status().isOk())
                .andExpect(view().name("registration"))
                .andExpect(model().attributeHasFieldErrors("user", "username"));
    }

    @Test
    @DisplayName("Публичная паста создаётся без текста в URL, открывается и считает просмотр")
    void publicPasteFlow() throws Exception {
        String username = unique("author");
        MockHttpSession session = registerAndLogin(username, username + "@example.com", "secret123");

        MvcResult created = createPaste(session, "Public review paste", "hello public paste", "Code", "#java #spring", "1 Day", "Public");
        String location = created.getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertFalse(location.contains("?text="), "Текст пасты не должен попадать в URL");
        String hash = location.substring(1);
        redisKeysToClean.add("views:" + hash);
        filesToClean.add(hash);

        mockMvc.perform(get(location).session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("show-paste"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Public review paste")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("hello public paste")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1 views")));

        mockMvc.perform(get("/" + unique("missing")).session(session))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Приватная паста доступна владельцу, но не другому пользователю, и не накручивает ему просмотры")
    void privatePasteOnlyForOwner() throws Exception {
        String ownerName = unique("owner");
        MockHttpSession ownerSession = registerAndLogin(ownerName, ownerName + "@example.com", "secret123");
        String hash = locationHash(createPaste(ownerSession, "Private review paste", "only owner text", "Code", "#private", "1 Day", "Private"));
        redisKeysToClean.add("views:" + hash);
        filesToClean.add(hash);

        mockMvc.perform(get("/" + hash).session(ownerSession))
                .andExpect(status().isOk())
                .andExpect(view().name("show-paste"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("only owner text")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1 views")));

        String viewerName = unique("viewer");
        MockHttpSession viewerSession = registerAndLogin(viewerName, viewerName + "@example.com", "secret123");
        redis.delete("views:" + hash);

        mockMvc.perform(get("/" + hash).session(viewerSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/private-paste"));
        assertEquals(null, redisViewCounter(hash), "Чужой пользователь не должен увеличивать просмотры приватной пасты");
    }

    @Test
    @DisplayName("UNLISTED-паста подтверждается письмом на email текущего пользователя, токен одноразовый")
    void unlistedPasteTwoFactorUsesCurrentUserEmail() throws Exception {
        when(emailSender.sendHtmlMessage(anyString(), anyString(), anyString())).thenReturn(true);
        String username = unique("unlisted");
        String email = username + "@example.com";
        MockHttpSession session = registerAndLogin(username, email, "secret123");

        MvcResult created = createPaste(session, "Unlisted review paste", "unlisted secret text", "Document", "#secret", "1 Hour", "Unlisted");
        String hash = locationHash(created);
        redisKeysToClean.add("views:" + hash);
        filesToClean.add(hash);

        mockMvc.perform(get("/" + hash).session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/two-factor-sent"));

        org.mockito.ArgumentCaptor<String> htmlCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendHtmlMessage(eq(email), anyString(), htmlCaptor.capture());
        Matcher matcher = TOKEN_PATTERN.matcher(htmlCaptor.getValue());
        assertTrue(matcher.find(), "В письме должна быть ссылка с токеном");
        String token = matcher.group(1);

        assertEquals(null, redisViewCounter(hash), "До подтверждения 2FA просмотр не учитывается");
        mockMvc.perform(get("/" + hash + "/two-factor-sent").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("на email вашей учётной записи")));

        mockMvc.perform(get("/" + hash + "/2fa/" + token).session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("show-paste"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("unlisted secret text")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1 views")));

        mockMvc.perform(get("/" + hash + "/2fa/" + token).session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/" + hash + "/2fa/wrong-two-factor-hash"));
    }

    @Test
    @DisplayName("Восстановление пароля: письмо ведёт на кастомную страницу, пароль меняется только при совпадении подтверждения")
    void passwordRecoveryFlow() throws Exception {
        when(emailSender.sendMessage(anyString(), anyString(), anyString())).thenReturn(true);
        String username = unique("reset");
        String email = username + "@example.com";
        register(username, email, "oldpass123");

        mockMvc.perform(post("/ott/generate").with(csrf()).param("username", username))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login/ott?sent=true"));

        org.mockito.ArgumentCaptor<String> textCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendMessage(eq(email), anyString(), textCaptor.capture());
        Matcher tokenMatcher = Pattern.compile("token=([^&\\s]+)").matcher(textCaptor.getValue());
        assertTrue(tokenMatcher.find(), "В письме должна быть ссылка с OTT-токеном");
        String token = tokenMatcher.group(1);

        mockMvc.perform(get("/login/ott").param("token", token))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"ottTokenForm\"")));

        MvcResult loginResult = mockMvc.perform(post("/login/ott").with(csrf()).param("token", token))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login/change-password"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
        assertNotNull(session);

        mockMvc.perform(get("/login/change-password").session(session))
                .andExpect(status().isOk())
                .andExpect(view().name("change-password"));

        mockMvc.perform(post("/login/change-password").with(csrf()).session(session)
                        .param("password", "newpass123")
                        .param("confirmPassword", "different123"))
                .andExpect(status().isOk())
                .andExpect(view().name("change-password"))
                .andExpect(model().attributeHasFieldErrors("user", "confirmPassword"));

        mockMvc.perform(post("/login/change-password").with(csrf()).session(session)
                        .param("password", "newpass123")
                        .param("confirmPassword", "newpass123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    private String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }

    private void register(String username, String email, String password) throws Exception {
        usernamesToClean.add(username);
        mockMvc.perform(post("/registration").with(csrf())
                        .param("firstname", "Test")
                        .param("lastname", "User")
                        .param("username", username)
                        .param("email", email)
                        .param("password", password))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
    }

    private MockHttpSession registerAndLogin(String username, String email, String password) throws Exception {
        register(username, email, password);
        MvcResult result = mockMvc.perform(formLogin().user(username).password(password))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"))
                .andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session, "После входа должна быть создана сессия");
        return session;
    }

    private MvcResult createPaste(MockHttpSession session, String title, String text, String category,
                                  String tags, String expiration, String access) throws Exception {
        return mockMvc.perform(post("/").with(csrf()).session(session)
                        .param("title", title)
                        .param("paste", text)
                        .param("category", category)
                        .param("tag", tags)
                        .param("expiration", expiration)
                        .param("access", access))
                .andExpect(status().is3xxRedirection())
                .andReturn();
    }

    private String locationHash(MvcResult result) {
        String location = result.getResponse().getRedirectedUrl();
        assertNotNull(location);
        assertFalse(location.contains("?text="), "Текст пасты не должен попадать в URL");
        return location.substring(1);
    }

    private String redisViewCounter(String hash) {
        return redis.opsForValue().get("views:" + hash);
    }
}
