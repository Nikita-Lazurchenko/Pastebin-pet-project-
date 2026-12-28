package pet.project.paste.api;

public record AccessRequest(String email, String token, Long viewerId) {
}
