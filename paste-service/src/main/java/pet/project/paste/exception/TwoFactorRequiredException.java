package pet.project.paste.exception;

public class TwoFactorRequiredException extends RuntimeException {
    public TwoFactorRequiredException(String hash) {
        super("Two-factor verification is required for paste " + hash);
    }
}
