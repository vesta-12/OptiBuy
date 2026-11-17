package kz.optibuy.catalog.persistence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import kz.optibuy.catalog.imports.ColumnInfo;
import kz.optibuy.catalog.imports.ColumnMapping;
import kz.optibuy.catalog.imports.ImportStats;
import kz.optibuy.catalog.imports.SheetName;

/**
 * A price list that was uploaded, and where it is on its way to the offers (M-04). The file itself is in
 * {@code file_content} (D-27: in the database for the pilot) and is not mapped here: it is read and written by
 * {@link PriceImportFiles}, so that listing imports never loads megabytes.
 * <p>
 * {@code status}: {@code NEEDS_MAPPING} (no confident mapping yet), {@code READY_FOR_REVIEW} (rows are parsed and wait for
 * a person), {@code PUBLISHED}, {@code FAILED} (the file cannot be read), {@code CANCELLED}. Parsing is done during the
 * upload, so {@code UPLOADED}, {@code PARSING} and {@code PUBLISHING} are never stored.
 */
@Entity
@Table(name = "price_import")
public class PriceImport {

    public static final String STATUS_NEEDS_MAPPING = "NEEDS_MAPPING";
    public static final String STATUS_READY_FOR_REVIEW = "READY_FOR_REVIEW";
    public static final String STATUS_PUBLISHED = "PUBLISHED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String TARGET_SUPPLIER_PUBLIC = "SUPPLIER_PUBLIC";

    @Id
    private UUID id;

    @Column(name = "supplier_id", nullable = false)
    private UUID supplierId;

    @Column(nullable = false, length = 32)
    private String target;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "file_name", nullable = false, length = 255)
    private String fileName;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<SheetName> sheets;

    @Column(length = 100)
    private String sheet;

    @Column(name = "header_row")
    private Integer headerRow;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<ColumnInfo> columns;

    @JdbcTypeCode(SqlTypes.JSON)
    private ColumnMapping mapping;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private ImportStats stats;

    @Column(name = "failure_code", length = 64)
    private String failureCode;

    @Column(name = "failure_message", length = 1000)
    private String failureMessage;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Version
    private Long version;

    protected PriceImport() {
    }

    // ------------------------------------------------------------------------------------------------- reading

    public UUID getId() {
        return id;
    }

    public UUID getSupplierId() {
        return supplierId;
    }

    public String getTarget() {
        return target;
    }

    public String getStatus() {
        return status;
    }

    public String getFileName() {
        return fileName;
    }

    public String getContentType() {
        return contentType;
    }

    public long getFileSize() {
        return fileSize;
    }

    public List<String> getSheets() {
        return sheets == null ? List.of() : sheets.stream().map(SheetName::value).toList();
    }

    public String getSheet() {
        return sheet;
    }

    public Integer getHeaderRow() {
        return headerRow;
    }

    public List<ColumnInfo> getColumns() {
        return columns == null ? List.of() : columns;
    }

    public ColumnMapping getMapping() {
        return mapping;
    }

    public ImportStats getStats() {
        return stats == null ? ImportStats.empty() : stats;
    }

    public String getFailureCode() {
        return failureCode;
    }

    public String getFailureMessage() {
        return failureMessage;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    /** Rows can be changed and the mapping can be replaced while a person is still reviewing. */
    public boolean isOpen() {
        return STATUS_NEEDS_MAPPING.equals(status) || STATUS_READY_FOR_REVIEW.equals(status);
    }

    // ------------------------------------------------------------------------------------------------- changing

    /** What the parse found: the sheet and the header it read, the columns, the mapping used, and the state that follows. */
    public void parsed(List<String> sheets, String sheet, Integer headerRow, List<ColumnInfo> columns,
            ColumnMapping mapping, ImportStats stats, Instant now) {
        this.sheets = sheets.stream().map(SheetName::of).toList();
        this.sheet = sheet;
        this.headerRow = headerRow;
        this.columns = List.copyOf(columns);
        this.mapping = mapping;
        this.stats = stats;
        this.status = mapping == null ? STATUS_NEEDS_MAPPING : STATUS_READY_FOR_REVIEW;
        this.failureCode = null;
        this.failureMessage = null;
        this.updatedAt = now;
    }

    public void failed(String code, String message, Instant now) {
        this.status = STATUS_FAILED;
        this.failureCode = code;
        this.failureMessage = message.length() > 1000 ? message.substring(0, 1000) : message;
        this.updatedAt = now;
    }

    public void recount(ImportStats stats, Instant now) {
        this.stats = stats;
        this.updatedAt = now;
    }

    public void publish(ImportStats stats, Instant now) {
        this.status = STATUS_PUBLISHED;
        this.stats = stats;
        this.publishedAt = now;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        this.status = STATUS_CANCELLED;
        this.updatedAt = now;
    }
}
