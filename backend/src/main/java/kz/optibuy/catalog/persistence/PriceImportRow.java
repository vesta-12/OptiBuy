package kz.optibuy.catalog.persistence;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import kz.optibuy.catalog.imports.MatchInfo;
import kz.optibuy.catalog.imports.ParsedRow;
import kz.optibuy.catalog.imports.RowEvaluator.Verdict;
import kz.optibuy.catalog.imports.RowIssue;

/**
 * One line of an uploaded price list with what the system understood of it (M-04). {@code raw} is what the file said,
 * {@code parsed} what was understood, {@code issues} and {@code status} the verdict of
 * {@link kz.optibuy.catalog.imports.RowEvaluator}. The verdict is stored so that lists can be filtered in SQL; it is made
 * again from {@code parsed}, {@code match} and the flags after every change, never edited by hand.
 */
@Entity
@Table(name = "price_import_row")
public class PriceImportRow {

    @Id
    private UUID id;

    @Column(name = "price_import_id", nullable = false)
    private UUID priceImportId;

    @Column(name = "row_number", nullable = false)
    private int rowNumber;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, String> raw;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private ParsedRow parsed;

    @Column(nullable = false, length = 32)
    private String status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private List<RowIssue> issues;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private MatchInfo match;

    @Column(nullable = false, length = 32)
    private String action;

    @Column(name = "existing_offer_id")
    private UUID existingOfferId;

    @Column(nullable = false)
    private boolean acknowledged;

    @Version
    private Long version;

    protected PriceImportRow() {
    }

    public static PriceImportRow of(UUID priceImportId, int rowNumber, Map<String, String> raw, ParsedRow parsed,
            MatchInfo match, boolean excluded, Verdict verdict) {
        PriceImportRow row = new PriceImportRow();
        row.id = UUID.randomUUID();
        row.priceImportId = priceImportId;
        row.rowNumber = rowNumber;
        row.raw = raw;
        row.parsed = parsed;
        row.match = match;
        row.acknowledged = false;
        row.apply(verdict);
        return row;
    }

    public UUID getId() {
        return id;
    }

    public UUID getPriceImportId() {
        return priceImportId;
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public Map<String, String> getRaw() {
        return raw;
    }

    public ParsedRow getParsed() {
        return parsed;
    }

    public String getStatus() {
        return status;
    }

    public List<RowIssue> getIssues() {
        return issues;
    }

    public MatchInfo getMatch() {
        return match;
    }

    public String getAction() {
        return action;
    }

    public UUID getExistingOfferId() {
        return existingOfferId;
    }

    public boolean isAcknowledged() {
        return acknowledged;
    }

    public long getVersion() {
        return version == null ? 0 : version;
    }

    public boolean isExcluded() {
        return "EXCLUDED".equals(status);
    }

    public void changeParsed(ParsedRow parsed) {
        this.parsed = parsed;
    }

    public void changeMatch(MatchInfo match) {
        this.match = match;
    }

    public void acknowledge(boolean acknowledged) {
        this.acknowledged = acknowledged;
    }

    /** The verdict of the evaluator becomes the status, the issues and what publication would do. */
    public void apply(Verdict verdict) {
        this.status = verdict.status();
        this.issues = verdict.issues();
        this.action = verdict.action();
        this.existingOfferId = verdict.existingOfferId();
    }
}
