package kz.optibuy.files.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The choice of the store of the bytes of files by {@code optibuy.files.*} (D-32); no server is needed. */
class FilesConfigTests {

    private static final FilesProperties.S3 FAKE = new FilesProperties.S3("http://localhost:1", "us-east-1", "key", "secret",
            "uploads", true);

    @Test
    void theStoreIsChosenByTheProperty() {
        FilesConfig config = new FilesConfig();

        assertThat(config.blobStore(new FilesProperties("db", new FilesProperties.S3(null, "us-east-1", null, null, "uploads", true)), null))
                .isInstanceOf(DbBlobStore.class);
        assertThat(config.blobStore(new FilesProperties("s3", FAKE), null)).isInstanceOf(S3BlobStore.class);
    }

    @Test
    void aWrongOrIncompleteConfigurationStopsTheStart() {
        FilesProperties.S3 nothing = new FilesProperties.S3("", "us-east-1", "", "", "uploads", true);

        assertThatThrownBy(() -> new FilesProperties("ftp", nothing)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FilesProperties("s3", nothing)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("optibuy.files.s3");
        assertThat(new FilesProperties("db", nothing).store()).isEqualTo("db");
    }
}
