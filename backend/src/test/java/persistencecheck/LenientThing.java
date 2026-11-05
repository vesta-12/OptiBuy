package persistencecheck;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import kz.optibuy.shared.measure.Quantity;

/** Test-only: how the experiment of {@code B0-05} advises a snapshot to be written. See {@link SnapshotThing}. */
@Entity
@Table(name = "jsonb_check_lenient")
public class LenientThing {

    /** Tolerates fields of a newer code; a missing version is an error, not a zero. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Snapshot(int schemaVersion, Quantity need) {

        @JsonCreator
        static Snapshot fromJson(@JsonProperty(value = "schemaVersion", required = true) int schemaVersion,
                @JsonProperty("need") Quantity need) {
            return new Snapshot(schemaVersion, need);
        }
    }

    @Id
    Long id;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload")
    Snapshot payload;

    protected LenientThing() {
    }

    public Snapshot payload() {
        return payload;
    }
}
