package pet.project.paste.storage;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Slf4j
@Service
@RequiredArgsConstructor
public class LocalDriveService implements PasteContentStore {

    private final GeneratorHash generatorHash;

    @Value("${spring.storage.local_drive.path}")
    private String pathToLocalDrive;

    @Override
    public String store(String paste) {
        String pasteHash = generatorHash.getHash();
        Path path = resolvePastePath(pasteHash);
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, paste, StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            log.error("Error writing file to local disk: {}", e.getMessage(), e);
            try {
                Files.deleteIfExists(path);
            } catch (IOException cleanupError) {
                log.warn("Could not clean up partially written paste file {}", path, cleanupError);
            }
            throw new RuntimeException("Failed to save paste", e);
        }
        return pasteHash;
    }

    @Override
    public String load(String pasteHash) {
        Path path = resolvePastePath(pasteHash);
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Error reading paste file {}", path, e);
            throw new RuntimeException("Failed to read paste", e);
        }
    }

    @Override
    public void delete(String pasteHash) {
        Path path = resolvePastePath(pasteHash);
        try {
            if (!Files.deleteIfExists(path)) {
                log.debug("Paste file already absent: {}", path);
            }
        } catch (IOException e) {
            log.error("Error deleting paste file {}", path, e);
            throw new RuntimeException("Failed to delete paste file", e);
        }
    }

    private Path resolvePastePath(String pasteHash) {
        if (pasteHash == null || pasteHash.isBlank()
                || pasteHash.contains("/") || pasteHash.contains("\\") || pasteHash.contains("..")) {
            throw new IllegalArgumentException("Invalid paste hash");
        }
        Path baseDirectory = Paths.get(pathToLocalDrive).toAbsolutePath().normalize();
        Path path = baseDirectory.resolve(pasteHash + ".txt").normalize();
        if (!path.startsWith(baseDirectory)) {
            throw new IllegalArgumentException("Invalid paste path");
        }
        return path;
    }
}
