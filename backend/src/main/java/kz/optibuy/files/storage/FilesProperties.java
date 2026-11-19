package kz.optibuy.files.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param store {@code db} (default: the bytes in PostgreSQL) or {@code s3}
 * @param s3 used with {@code store=s3} only; the keys come from the environment and are never logged
 */
@ConfigurationProperties(prefix = "optibuy.files")
public record FilesProperties(@DefaultValue("db") String store, @DefaultValue S3 s3) {

    /** @param pathStyle {@code http://host/bucket/key}: what MinIO needs */
    public record S3(String endpoint, @DefaultValue("us-east-1") String region, String accessKey, String secretKey,
            @DefaultValue("uploads") String bucket, @DefaultValue("true") boolean pathStyle) {
    }

    public FilesProperties {
        if (!"db".equals(store) && !"s3".equals(store)) {
            throw new IllegalArgumentException("optibuy.files.store must be db or s3: " + store);
        }
        if ("s3".equals(store) && (blank(s3.endpoint()) || blank(s3.accessKey()) || blank(s3.secretKey()) || blank(s3.bucket()))) {
            throw new IllegalArgumentException(
                    "optibuy.files.store=s3 needs optibuy.files.s3.endpoint, access-key, secret-key and bucket");
        }
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
