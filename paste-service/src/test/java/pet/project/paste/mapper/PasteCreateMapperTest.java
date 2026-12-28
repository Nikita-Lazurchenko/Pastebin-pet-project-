package pet.project.paste.mapper;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pet.project.paste.domain.Access;
import pet.project.paste.domain.Category;
import pet.project.paste.domain.Expiration;
import pet.project.paste.domain.Paste;
import pet.project.paste.dto.PasteCreateDto;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PasteCreateMapperTest {

    private final PasteCreateMapper mapper = new PasteCreateMapper();

    @Test
    @DisplayName("Маппер разбирает enum-поля, удаляет дубли тегов и выставляет срок хранения")
    void mapFrom_ValidDto() {
        PasteCreateDto dto = new PasteCreateDto();
        dto.setPaste("class Demo {}");
        dto.setCategory("code");
        dto.setAccess("UNLISTED");
        dto.setExpiration("10 Minutes");
        dto.setTag("  #java   #spring   #java  ");
        dto.setTitle("  Demo title  ");

        Paste paste = mapper.mapFrom(dto);

        assertEquals(Category.CODE, paste.getCategory());
        assertEquals(Access.UNLISTED, paste.getAccess());
        assertEquals(Expiration.TEN_MINUTES, paste.getExpiration());
        assertEquals(List.of("#java", "#spring"), new ArrayList<>(paste.getTags()));
        assertTrue(paste.getTwoFactorAuthentication());
        assertEquals("Demo title", paste.getTitle());
        assertEquals(paste.getCreatedAt().plusMinutes(10), paste.getDeletedAt());
    }

    @Test
    @DisplayName("Пустые теги допустимы и превращаются в пустое множество")
    void mapFrom_BlankTags_ReturnsEmptySet() {
        PasteCreateDto dto = validDto();
        dto.setTag("   ");

        Paste paste = mapper.mapFrom(dto);

        assertTrue(paste.getTags().isEmpty());
        assertFalse(paste.getTwoFactorAuthentication());
        assertEquals(Access.PUBLIC, paste.getAccess());
    }

    @Test
    @DisplayName("Неизвестный срок хранения отклоняется, а не превращается молча в NEVER")
    void mapFrom_UnknownExpiration_Throws() {
        PasteCreateDto dto = validDto();
        dto.setExpiration("Forever and ever");

        assertThrows(IllegalArgumentException.class, () -> mapper.mapFrom(dto));
    }

    @Test
    @DisplayName("Неизвестная категория или доступ отклоняются")
    void mapFrom_UnknownCategoryOrAccess_Throws() {
        PasteCreateDto badCategory = validDto();
        badCategory.setCategory("video");
        assertThrows(IllegalArgumentException.class, () -> mapper.mapFrom(badCategory));

        PasteCreateDto badAccess = validDto();
        badAccess.setAccess("secret");
        assertThrows(IllegalArgumentException.class, () -> mapper.mapFrom(badAccess));
    }

    private PasteCreateDto validDto() {
        PasteCreateDto dto = new PasteCreateDto();
        dto.setPaste("text");
        dto.setCategory("Code");
        dto.setAccess("Public");
        dto.setExpiration("Never");
        dto.setTag("#java");
        dto.setTitle("Title");
        return dto;
    }
}
