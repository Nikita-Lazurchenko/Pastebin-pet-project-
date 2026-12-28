package pet.project.paste.storage;

import io.minio.BucketExistsArgs;
import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "spring.storage.type", havingValue = "minio")
public class MinioHealthIndicator implements HealthIndicator {
    private final MinioClient minioClient;
    private final String bucket;

    public MinioHealthIndicator(
            MinioClient minioClient,
            @Value("${spring.storage.minio.bucket:pastebin}") String bucket) {
        this.minioClient = minioClient;
        this.bucket = bucket;
    }

    @Override
    public Health health() {
        try {
            if (minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                return Health.up().build();
            }
            return Health.down().build();
        } catch (Exception e) {
            return Health.down(e).build();
        }
    }
}
