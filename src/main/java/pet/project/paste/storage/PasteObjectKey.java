package pet.project.paste.storage;

final class PasteObjectKey {
    private static final String EXTENSION = ".txt";

    private PasteObjectKey() {
    }

    static String of(String pasteHash) {
        if (pasteHash == null || pasteHash.isBlank()
                || pasteHash.contains("/") || pasteHash.contains("\\") || pasteHash.contains("..")) {
            throw new IllegalArgumentException("Invalid paste hash");
        }
        return pasteHash + EXTENSION;
    }
}
