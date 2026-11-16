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

    @Column(nullable = false, length = 32)
    private String city;

    @Column(name = "name_ru", nullable = false, length = 200)
    private String nameRu;

    @Column(name = "name_kk", length = 200)
    private String nameKk;

    @Column(name = "description_ru", length = 1000)
    private String descriptionRu;

    @Column(name = "description_kk", length = 1000)
    private String descriptionKk;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(nullable = false)
    private boolean archived;

    protected DeliveryZone() {
    }

    public UUID getId() {
        return id;
    }

    public String getCity() {
        return city;
    }

    public String getNameRu() {
        return nameRu;
    }

    public String getNameKk() {
        return nameKk;
    }

    public String getDescriptionRu() {
        return descriptionRu;
    }

    public String getDescriptionKk() {
        return descriptionKk;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isArchived() {
        return archived;
    }
}
