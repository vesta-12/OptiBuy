package kz.optibuy.catalog.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * The file of a price list, which lives in the database for the pilot (D-27). It is kept out of the {@link PriceImport}
 * entity, so a list of imports never loads the files. The row is made here (the column is required); everything else about
 * the import is the entity's.
 */
@Repository
public class PriceImportFiles {

    private final NamedParameterJdbcTemplate jdbc;

    PriceImportFiles(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A new import: the file, in the state it starts with ({@code READY_FOR_REVIEW} is set by the parse that follows). */
    public UUID insert(UUID supplierId, UUID createdBy, String fileName, String contentType, byte[] content, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into price_import (id, supplier_id, target, status, file_name, content_type, file_size, file_content,
                    sheets, columns, stats, created_by, created_at, updated_at, version)
                values (:id, :supplierId, 'SUPPLIER_PUBLIC', 'NEEDS_MAPPING', :name, :type, :size, :content,
                    '[]'::jsonb, '[]'::jsonb, '{}'::jsonb, :createdBy, :now, :now, 0)""",
                new MapSqlParameterSource("id", id).addValue("supplierId", supplierId).addValue("name", fileName)
                        .addValue("type", contentType).addValue("size", content.length).addValue("content", content)
                        .addValue("createdBy", createdBy).addValue("now", Timestamp.from(now)));
        return id;
    }

    public Optional<byte[]> content(UUID importId) {
        List<byte[]> found = jdbc.query("select file_content from price_import where id = :id",
                new MapSqlParameterSource("id", importId), (row, number) -> row.getBytes("file_content"));
        return found.stream().findFirst();
    }
}
