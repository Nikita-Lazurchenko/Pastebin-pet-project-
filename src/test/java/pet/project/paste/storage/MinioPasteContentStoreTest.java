package pet.project.paste.storage;

import io.minio.MinioClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class MinioPasteContentStoreTest {
    private static final String BUCKET = "pastebin-test";
    private static final DockerImageName MINIO_IMAGE = DockerImageName
            .parse("bitnamilegacy/minio:2025.7.23-debian-12-r5")
            .asCompatibleSubstituteFor("minio/minio");

    @Container
    static final MinIOContainer MINIO = new MinIOContainer(MINIO_IMAGE)
            .withUserName("pastebin")
            .withPassword("pastebin-secret")
            .withCommand("/opt/bitnami/scripts/minio/run.sh");

    @Test
    void storesLoadsAndDeletesPasteInMinio() {
        contextRunner().run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(PasteContentStore.class);
            PasteContentStore store = context.getBean(PasteContentStore.class);
            assertThat(store).isInstanceOf(MinioPasteContentStore.class);

            String paste = "Текст пасты в MinIO\nsecond line";
            String hash = store.store(paste);

            assertThat(store.load(hash)).isEqualTo(paste);

            store.delete(hash);
            assertThatThrownBy(() -> store.load(hash))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessage("Failed to read paste");
        });
    }

    private ApplicationContextRunner contextRunner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(MinioStorageConfig.class, MinioPasteContentStore.class, GeneratorHash.class)
                .withPropertyValues(
                        "spring.storage.type=minio",
                        "spring.storage.minio.endpoint=" + MINIO.getS3URL(),
                        "spring.storage.minio.access-key=" + MINIO.getUserName(),
                        "spring.storage.minio.secret-key=" + MINIO.getPassword(),
                        "spring.storage.minio.bucket=" + BUCKET
                );
    }
}
