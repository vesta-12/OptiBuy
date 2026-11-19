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
 * The {@code s3} store of the bytes of files (D-32) against a real S3-compatible server: Adobe S3Mock. MinIO is not used here
 * because its images are no longer pulled from public registries without a login (CI has none). The {@code db} store is
 * exercised through the API in {@code FilesApiTests}; the choice by the properties is in {@code FilesConfigTests}.
 */
class BlobStoreTests {

    private static final String KEY = "s3-test-user";
    private static final String SECRET = "s3-test-secret-0123";
    private static final String BUCKET = "uploads";

    private static GenericContainer<?> server;
    private static FilesProperties.S3 s3;

    @BeforeAll
    static void startServer() {
        // S3Mock accepts any key and secret; the store still sends them signed, as it does to a real S3
        server = new GenericContainer<>(DockerImageName.parse("adobe/s3mock:4.7.0"))
                .withExposedPorts(9090)
                .waitingFor(Wait.forListeningPort());
        server.start();
        s3 = new FilesProperties.S3("http://" + server.getHost() + ":" + server.getMappedPort(9090), "us-east-1", KEY, SECRET, BUCKET, true);
        try (S3Client admin = FilesConfig.s3Client(s3)) {
            admin.createBucket(CreateBucketRequest.builder().bucket(BUCKET).build());
        }
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop();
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
