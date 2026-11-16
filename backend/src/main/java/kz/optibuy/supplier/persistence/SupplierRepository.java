package kz.optibuy.supplier.persistence;

import java.util.Set;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SupplierRepository extends JpaRepository<Supplier, UUID> {

    @Query("select s.id from Supplier s where s.publishedAt is not null")
    Set<UUID> findPublishedIds();
}
