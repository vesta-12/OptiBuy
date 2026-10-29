package kz.optibuy.identity.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import kz.optibuy.identity.MembershipRole;

/**
 * Every lookup of a membership that starts from an organization takes the organization id as well,
 * so a membership of another organization can never be reached through a path of this one.
 */
public interface OrganizationMembershipRepository extends JpaRepository<OrganizationMembership, UUID> {

    @Query("select m.role from OrganizationMembership m where m.organization.id = :organizationId and m.user.id = :userId")
    Optional<MembershipRole> findRole(@Param("organizationId") UUID organizationId, @Param("userId") UUID userId);

    @EntityGraph(attributePaths = "organization")
    Page<OrganizationMembership> findByUser_Id(UUID userId, Pageable pageable);

    @EntityGraph(attributePaths = "organization")
    List<OrganizationMembership> findByUser_IdOrderByOrganization_NameAscIdAsc(UUID userId);

    @EntityGraph(attributePaths = "organization")
    Optional<OrganizationMembership> findByOrganization_IdAndUser_Id(UUID organizationId, UUID userId);

    @EntityGraph(attributePaths = "user")
    Page<OrganizationMembership> findByOrganization_Id(UUID organizationId, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    Optional<OrganizationMembership> findByIdAndOrganization_Id(UUID id, UUID organizationId);

    boolean existsByOrganization_IdAndUser_Id(UUID organizationId, UUID userId);

    long countByOrganization_IdAndRole(UUID organizationId, MembershipRole role);
}
