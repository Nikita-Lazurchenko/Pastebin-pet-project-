package pet.project.paste.exception;

public class InvalidTwoFactorException extends RuntimeException {
    public InvalidTwoFactorException(String hash) {
        super("Two-factor token is invalid or expired for paste " + hash);
    }
}
