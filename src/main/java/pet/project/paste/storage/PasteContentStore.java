package pet.project.paste.storage;

public interface PasteContentStore {
    String store(String paste);
    String load(String pasteHash);
    void delete(String pasteHash);
}
