package pet.project.paste.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.storage.type=local",
        "spring.storage.local_drive.path=build/test-storage/",
        "paste.internal-token=test-internal-token",
        "paste.public-url=http://localhost:8080"
})
@AutoConfigureMockMvc
class PasteApiIntegrationTest {
    private static final String TOKEN_HEADER = "X-Internal-Token";
    private static final String TOKEN = "test-internal-token";
    private static final AtomicLong NEXT_AUTHOR_ID = new AtomicLong(100_000);
    private static final Pattern TOKEN_PATTERN = Pattern.compile("/2fa/([A-Za-z0-9_-]+)");
    private static final Pattern HASH_PATTERN = Pattern.compile("\"hash\":\"([^\"]+)\"");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private StringRedisTemplate redis;
    @MockitoBean
    private EmailSender emailSender;

    private final List<Long> authorIds = new ArrayList<>();
    private final List<String> hashes = new ArrayList<>();
    private final List<String> redisKeys = new ArrayList<>();

    @AfterEach
    void cleanTestData() {
        if (!redisKeys.isEmpty()) {
            redis.delete(redisKeys);
        }
        for (Long authorId : authorIds) {
            jdbcTemplate.update("DELETE FROM pastebin.pastes WHERE author_id = ?", authorId);
        }
        for (String hash : hashes) {
            try {
                Files.deleteIfExists(Path.of("build", "test-storage", hash + ".txt"));
            } catch (IOException ignored) {
            }
        }
        authorIds.clear();
        hashes.clear();
        redisKeys.clear();
    }

    @Test
    @DisplayName("Создаёт публичную пасту, считает просмотры и возвращает списки")
    void createsPublicPasteAndCountsViews() throws Exception {
        long authorId = nextAuthorId();
        String hash = createPaste(authorId, "Public title", "Public content", "Public", "1 Day", "Code", "#java");
        redisKeys.add("views:" + hash);

        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pastebin.pastes WHERE paste_hash = ?", Integer.class, hash));
        assertTrue(Files.exists(Path.of("build", "test-storage", hash + ".txt")));

        mockMvc.perform(get("/api/pastes/{hash}", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .param("viewerId", "900001"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"title\":\"Public title\"")))
                .andExpect(content().string(containsString("\"paste\":\"Public content\"")))
                .andExpect(content().string(containsString("\"views\":\"1\"")));

        mockMvc.perform(get("/api/pastes/{hash}", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .param("viewerId", "900001"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"views\":\"2\"")));

        mockMvc.perform(get("/api/pastes/public").header(TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(hash)))
                .andExpect(content().string(containsString("Public title")));

        mockMvc.perform(get("/api/pastes/author/{authorId}", authorId).header(TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(hash)));
    }

    @Test
    @DisplayName("Приватная паста доступна только автору и не увеличивает просмотры при отказе")
    void privatePasteIsOnlyVisibleToOwner() throws Exception {
        long authorId = nextAuthorId();
        String hash = createPaste(authorId, "Private title", "Private content", "Private", "1 Day", "Code", "#secret");
        redisKeys.add("views:" + hash);

        mockMvc.perform(get("/api/pastes/{hash}", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .param("viewerId", String.valueOf(authorId + 1)))
                .andExpect(status().isForbidden())
                .andExpect(content().string(containsString("PRIVATE_PASTE")));

        mockMvc.perform(get("/api/pastes/{hash}", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .param("viewerId", String.valueOf(authorId)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Private content")))
                .andExpect(content().string(containsString("\"views\":\"1\"")));
    }

    @Test
    @DisplayName("UNLISTED-паста требует 2FA, отправляет ссылку и принимает токен один раз")
    void unlistedPasteRequiresTwoFactorAndEmailLink() throws Exception {
        long authorId = nextAuthorId();
        String email = unique("receiver") + "@example.com";
        when(emailSender.sendPasteAccessEmail(eq(email), anyString())).thenReturn(true);
        String hash = createPaste(authorId, "Unlisted title", "Unlisted content", "Unlisted", "1 Hour", "Code", "#secret");
        redisKeys.add("views:" + hash);
        redisKeys.add("2fa:" + hash + ":" + email);

        mockMvc.perform(get("/api/pastes/{hash}", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .param("viewerId", String.valueOf(authorId)))
                .andExpect(status().isPreconditionRequired())
                .andExpect(content().string(containsString("TWO_FACTOR_REQUIRED")));

        mockMvc.perform(post("/api/pastes/{hash}/access-link", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\"}"))
                .andExpect(status().isNoContent());

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendPasteAccessEmail(eq(email), linkCaptor.capture());
        Matcher matcher = TOKEN_PATTERN.matcher(linkCaptor.getValue());
        assertTrue(matcher.find());
        String twoFactorToken = matcher.group(1);
        assertTrue(linkCaptor.getValue().startsWith("http://localhost:8080/" + hash + "/2fa/"));

        mockMvc.perform(post("/api/pastes/{hash}/access", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"token\":\"" + twoFactorToken
                                + "\",\"viewerId\":" + authorId + "}"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Unlisted content")))
                .andExpect(content().string(containsString("\"views\":\"1\"")));

        mockMvc.perform(post("/api/pastes/{hash}/access", hash)
                        .header(TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"token\":\"" + twoFactorToken
                                + "\",\"viewerId\":" + authorId + "}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("INVALID_TWO_FACTOR")));
    }

    @Test
    @DisplayName("Запросы без внутреннего токена отклоняются")
    void rejectsRequestsWithoutInternalToken() throws Exception {
        mockMvc.perform(get("/api/pastes/public"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("UNAUTHORIZED")));

        mockMvc.perform(post("/api/pastes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Отсутствующая паста возвращает 404, а некорректное создание — 400")
    void notFoundAndValidationErrors() throws Exception {
        mockMvc.perform(get("/api/pastes/missingHash")
                        .header(TOKEN_HEADER, TOKEN)
                        .param("viewerId", "1"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("PASTE_NOT_FOUND")));

        mockMvc.perform(post("/api/pastes")
                        .header(TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"paste\":\"text\",\"category\":\"Code\","
                                + "\"expiration\":\"1 Day\",\"access\":\"Public\",\"authorId\":1,"
                                + "\"authorUsername\":\"alice\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("INVALID_REQUEST")));
    }

    private String createPaste(long authorId, String title, String text, String access,
                               String expiration, String category, String tag) throws Exception {
        String body = """
                {"title":"%s","paste":"%s","category":"%s","tag":"%s","expiration":"%s","access":"%s",
                 "authorId":%d,"authorUsername":"%s"}
                """.formatted(title, text, category, tag, expiration, access, authorId, "author_" + authorId);
        MvcResult result = mockMvc.perform(post("/api/pastes")
                        .header(TOKEN_HEADER, TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn();
        String response = result.getResponse().getContentAsString();
        Matcher matcher = HASH_PATTERN.matcher(response);
        assertTrue(matcher.find(), response);
        String hash = matcher.group(1);
        assertNotNull(hash);
        assertFalse(hash.isBlank());
        hashes.add(hash);
        return hash;
    }

    private long nextAuthorId() {
        long id = NEXT_AUTHOR_ID.incrementAndGet();
        authorIds.add(id);
        return id;
    }

    private String unique(String prefix) {
        return prefix + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    }
}
