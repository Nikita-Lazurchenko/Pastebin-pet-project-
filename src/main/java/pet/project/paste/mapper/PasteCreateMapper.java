package pet.project.paste.mapper;

import org.springframework.stereotype.Component;
import pet.project.paste.domain.*;
import pet.project.paste.dto.PasteCreateDto;
import pet.project.shared.mapper.Mapper;


import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

@Component
public class PasteCreateMapper implements Mapper<Paste, PasteCreateDto> {

    @Override
    public Paste mapFrom(PasteCreateDto pasteCreateDto) {
        Category category = Category.valueOf(pasteCreateDto.getCategory().trim().toUpperCase(Locale.ROOT));
        Access access = Access.valueOf(pasteCreateDto.getAccess().trim().toUpperCase(Locale.ROOT));
        Expiration expiration = Expiration.fromDescription(pasteCreateDto.getExpiration());
        LocalDateTime now = LocalDateTime.now();

        return Paste.builder()
                .category(category)
                .tags(parseTags(pasteCreateDto.getTag()))
                .expiration(expiration)
                .createdAt(now)
                .deletedAt(expiration.getExpirationDate(now))
                .access(access)
                .twoFactorAuthentication(access == Access.UNLISTED)
                .title(pasteCreateDto.getTitle().trim())
                .build();
    }

    private Set<String> parseTags(String rawTags) {
        Set<String> tags = new LinkedHashSet<>();
        if (rawTags == null || rawTags.isBlank()) {
            return tags;
        }
        for (String tag : rawTags.trim().split("\\s+")) {
            if (!tag.isBlank()) {
                tags.add(tag);
            }
        }
        return tags;
    }

}
