package pet.project.paste.dto;


import java.time.Instant;

public record CachedPasteDto(
        Long id,
        String pasteHash,
        String category,
        String tags,
        String expiration,
        String access,
        Instant createdAt,
        Instant deletedAt,
        String title,
        Long views,
        Double rating,
        Long userId,
        String username
) {}
