package persistencecheck;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Test-only entity for the JSONB experiment of {@code B0-05}. Outside {@code kz.optibuy} for the same
 * reason as {@link PricedThing}: the application must never see it, and its table exists only inside
 * {@code JsonbExperimentTests}.
 */
@Entity
@Table(name = "jsonb_check_thing")
public class SnapshotThing {

    @Id
    Long id;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload")
    MeasureSnapshot payload;

    protected SnapshotThing() {
    }

    public SnapshotThing(Long id, MeasureSnapshot payload) {
        this.id = id;
        this.payload = payload;
    }

    public MeasureSnapshot payload() {
        return payload;
    }

    public void replacePayload(MeasureSnapshot payload) {
        this.payload = payload;
    }
}
