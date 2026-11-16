package kz.optibuy.reference.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import org.hibernate.annotations.Immutable;

/** A delivery zone of the dictionary. Read-only here: the dictionary is filled outside the API. */
@Entity
@Immutable
@Table(name = "delivery_zone")
public class DeliveryZone {

    @Id
    private UUID id;

    @Column(name = "name_ru", nullable = false, length = 200)
    private String nameRu;

    @Column(name = "name_kk", length = 200)
    private String nameKk;

    @Column(nullable = false)
    private boolean archived;

    protected DeliveryZone() {
    }

    public UUID getId() {
        return id;
    }

    public String getNameRu() {
        return nameRu;
    }

    public String getNameKk() {
        return nameKk;
    }

    public boolean isArchived() {
        return archived;
    }
}
