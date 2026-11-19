package kz.optibuy.files.storage;

import java.util.Optional;

/**
 * Where the bytes of the files are kept (D-32). One implementation is chosen by {@code optibuy.files.store}: {@code s3}
 * (MinIO locally, any S3 later) or {@code db} (a table in PostgreSQL, for the stand without S3). Nothing outside this
 * package knows which one it is, and the API does not change with it.
 * <p>
 * {@code put} is called after the record of the file is written in the same transaction, because the {@code db} store
 * points at it.
 */
public interface BlobStore {

    /** @param key the {@code storage_key} of the file: random, never built from its name */
    void put(String key, byte[] bytes, String contentType);

    /** Empty when the store holds nothing under the key. */
    Optional<byte[]> get(String key);
}
