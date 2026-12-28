package pet.project.paste.storage;

import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "spring.storage.type", havingValue = "minio")
public class MinioStorageConfig {

    @Bean
    public MinioClient minioClient(
            @Value("${spring.storage.minio.endpoint}") String endpoint,
            @Value("${spring.storage.minio.access-key}") String accessKey,
            @Value("${spring.storage.minio.secret-key}") String secretKey) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }
}
