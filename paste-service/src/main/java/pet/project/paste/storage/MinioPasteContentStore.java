package pet.project.paste.storage;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.errors.ErrorResponseException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@ConditionalOnProperty(name = "spring.storage.type", havingValue = "minio")
public class MinioPasteContentStore implements PasteContentStore {
    private static final String CONTENT_TYPE = "text/plain; charset=utf-8";

    private final MinioClient minioClient;
    private final GeneratorHash generatorHash;
    private final String bucket;

    public MinioPasteContentStore(
            MinioClient minioClient,
            GeneratorHash generatorHash,
            @Value("${spring.storage.minio.bucket:pastebin}") String bucket) {
        this.minioClient = minioClient;
        this.generatorHash = generatorHash;
        this.bucket = bucket;
    }

    @PostConstruct
    void ensureBucketExists() {
        try {
            if (minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                return;
            }
            try {
                minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("Created MinIO bucket {}", bucket);
            } catch (ErrorResponseException e) {
                String code = e.errorResponse() != null ? e.errorResponse().code() : null;
                if (!"BucketAlreadyOwnedByYou".equals(code) && !"BucketAlreadyExists".equals(code)) {
                    throw e;
                }
            }
        } catch (Exception e) {
            throw new IllegalStateException("Could not initialize MinIO bucket " + bucket, e);
        }
    }

    @Override
    public String store(String paste) {
        String pasteHash = generatorHash.getHash();
        String objectName = PasteObjectKey.of(pasteHash);
        byte[] content = paste.getBytes(StandardCharsets.UTF_8);
        try {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectName)
                    .data(content, content.length)
                    .contentType(CONTENT_TYPE)
                    .build());
        } catch (Exception e) {
            log.error("Error writing paste object {}/{} to MinIO: {}", bucket, objectName, e.getMessage(), e);
            cleanupQuietly(objectName);
            throw new RuntimeException("Failed to save paste", e);
        }
        return pasteHash;
    }

    @Override
    public String load(String pasteHash) {
        String objectName = PasteObjectKey.of(pasteHash);
        try (GetObjectResponse response = minioClient.getObject(
                GetObjectArgs.builder().bucket(bucket).object(objectName).build())) {
            return new String(response.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Error reading paste object {}/{} from MinIO: {}", bucket, objectName, e.getMessage(), e);
            throw new RuntimeException("Failed to read paste", e);
        }
    }

    @Override
    public void delete(String pasteHash) {
        String objectName = PasteObjectKey.of(pasteHash);
        try {
            minioClient.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(objectName).build());
        } catch (Exception e) {
            log.error("Error deleting paste object {}/{} from MinIO: {}", bucket, objectName, e.getMessage(), e);
            throw new RuntimeException("Failed to delete paste file", e);
        }
    }

    private void cleanupQuietly(String objectName) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(objectName).build());
        } catch (Exception cleanupError) {
            log.warn("Could not clean up MinIO object {}/{}", bucket, objectName, cleanupError);
        }
    }
}
