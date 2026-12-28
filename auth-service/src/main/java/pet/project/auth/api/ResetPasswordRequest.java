package pet.project.auth.api;

public record ResetPasswordRequest(String token, String password) {
}
