package kz.optibuy.supplier.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/**
 * A supplier profile. Read-only for now and mapped only as far as other modules need it: whether the profile is
 * published ({@code D-07}). The rest of the profile arrives with the supplier tasks.
 */
@Entity
@Immutable
@Table(name = "supplier")
public class Supplier {

    @Id
    private UUID id;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected Supplier() {
    }

    public UUID getId() {
        return id;
    }

    public boolean isPublished() {
        return publishedAt != null;
    }
}
