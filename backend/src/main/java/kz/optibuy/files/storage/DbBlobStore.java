package kz.optibuy.files.storage;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

/** The bytes in {@code stored_file_blob}, in the database of the application. The key is the id of the file. */
final class DbBlobStore implements BlobStore {

    private final NamedParameterJdbcTemplate jdbc;

    DbBlobStore(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        jdbc.update("insert into stored_file_blob (file_id, bytes) values (:id, :bytes)",
                new MapSqlParameterSource("id", UUID.fromString(key)).addValue("bytes", bytes));
    }

    @Override
    public Optional<byte[]> get(String key) {
        List<byte[]> found = jdbc.query("select bytes from stored_file_blob where file_id = :id",
                new MapSqlParameterSource("id", UUID.fromString(key)), (row, number) -> row.getBytes("bytes"));
        return found.stream().findFirst();
    }
}
