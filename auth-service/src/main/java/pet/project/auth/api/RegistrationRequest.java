package pet.project.auth.api;

public record RegistrationRequest(
        String firstname,
        String lastname,
        String username,
        String email,
        String password
) {
}
