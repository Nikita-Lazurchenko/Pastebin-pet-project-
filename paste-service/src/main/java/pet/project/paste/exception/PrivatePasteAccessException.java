package pet.project.paste.exception;

public class PrivatePasteAccessException extends RuntimeException {
    public PrivatePasteAccessException(String hash) {
        super("Paste " + hash + " is private");
    }
}
