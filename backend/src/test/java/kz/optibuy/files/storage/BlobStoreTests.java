package kz.optibuy.files.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;

/**
 * The {@code s3} store of the bytes of files (D-32) against a real MinIO (the image of {@code compose.yaml}). The {@code db} store is
 * exercised through the API in {@code FilesApiTests}; the choice by the properties is in {@code FilesConfigTests}.
 */
class BlobStoreTests {

    private static final String KEY = "minio-test-user";
    private static final String SECRET = "minio-test-password-0123";
    private static final String BUCKET = "uploads";

    private static GenericContainer<?> minio;
    private static FilesProperties.S3 s3;

    @BeforeAll
    static void startMinio() {
        minio = new GenericContainer<>(DockerImageName.parse("minio/minio:RELEASE.2025-09-07T16-13-09Z"))
                .withEnv("MINIO_ROOT_USER", KEY).withEnv("MINIO_ROOT_PASSWORD", SECRET)
                .withCommand("server", "/data").withExposedPorts(9000)
                .waitingFor(Wait.forHttp("/minio/health/ready").forPort(9000));
        minio.start();
        s3 = new FilesProperties.S3("http://" + minio.getHost() + ":" + minio.getMappedPort(9000), "us-east-1", KEY, SECRET, BUCKET, true);
        try (S3Client admin = FilesConfig.s3Client(s3)) {
            admin.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());
        }
    }

    @AfterAll
    static void stopMinio() {
        if (minio != null) {
            minio.stop();
        }
    }

    @Test
    void theS3StoreKeepsAndReturnsTheBytesAndAnswersEmptyForAMissingKey() {
        BlobStore store = new S3BlobStore(FilesConfig.s3Client(s3), BUCKET);
        String key = UUID.randomUUID().toString();
        byte[] bytes = new byte[] {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2, 3, (byte) 0xFF};

        assertThat(store.get(key)).isEmpty();
        store.put(key, bytes, "image/png");

        assertThat(store.get(key)).hasValue(bytes);
        assertThat(store.get(UUID.randomUUID().toString())).isEmpty();
    }
}
