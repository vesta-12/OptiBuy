package kz.optibuy.reference.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CategoryRecordRepository extends JpaRepository<CategoryRecord, UUID> {
}
