package kz.optibuy.staff.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import kz.optibuy.staff.StaffRole;

public interface StaffMemberRepository extends JpaRepository<StaffMember, UUID> {

    @Query("select s.role from StaffMember s where s.userId = :userId")
    Optional<StaffRole> findRole(@Param("userId") UUID userId);

    @Query("select s.userId from StaffMember s")
    List<UUID> findAllUserIds();
}
