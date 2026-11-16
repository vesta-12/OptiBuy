package kz.optibuy.identity.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface BranchRepository extends JpaRepository<Branch, UUID> {

    /** Every lookup of one branch goes through the organization: an id from a request is not proof of access. */
    Optional<Branch> findByIdAndOrganizationId(UUID id, UUID organizationId);

    /** The default branch first, then by name. A café has few branches; the contract promises up to 100. */
    List<Branch> findTop100ByOrganizationIdAndArchivedOrderByDefaultBranchDescNameAscIdAsc(UUID organizationId,
            boolean archived);

    Optional<Branch> findByOrganizationIdAndDefaultBranchTrue(UUID organizationId);

    boolean existsByOrganizationIdAndArchivedFalseAndIdNot(UUID organizationId, UUID id);

    boolean existsByOrganizationIdAndArchivedFalse(UUID organizationId);
}
