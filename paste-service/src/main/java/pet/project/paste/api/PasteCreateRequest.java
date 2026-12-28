package pet.project.paste.api;

public record PasteCreateRequest(
        String title,
        String paste,
        String category,
        String tag,
        String expiration,
        String access,
        Long authorId,
        String authorUsername) {
}
