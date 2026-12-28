package pet.project.web.client;

public record PasteCreateResult(boolean success, String hash) {
    public static PasteCreateResult success(String hash) {
        return new PasteCreateResult(true, hash);
    }

    public static PasteCreateResult failure() {
        return new PasteCreateResult(false, null);
    }
}
