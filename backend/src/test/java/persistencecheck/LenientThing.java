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

/** Test-only: how the experiment of {@code B0-05} advises the root of a snapshot to be written. See {@link SnapshotThing}. */
@Entity
@Table(name = "jsonb_check_lenient")
public class LenientThing {

    /** Tolerates fields of a newer code. The version is a whole number or an error: an int alone would read null as 0 and 7.9 as 7. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Snapshot(int schemaVersion, Quantity need) {

        @JsonCreator
        static Snapshot fromJson(@JsonProperty("schemaVersion") Object schemaVersion, @JsonProperty("need") Quantity need) {
            if (!(schemaVersion instanceof Integer version)) {
                throw new IllegalArgumentException("schemaVersion must be a whole number");
            }
            return new Snapshot(version, need);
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
