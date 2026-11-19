package kz.optibuy.identity.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface UserTourRepository extends JpaRepository<UserTour, UUID> {

    /**
     * Insert or replace the row of the user; the last write wins. {@code seenLiteral} is a PostgreSQL array
     * literal such as {@code {a,b}}; the keys are validated to {@code [a-z-]} before, so no quoting is needed.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            insert into user_tour (user_id, active, seen, updated_at)
            values (:userId, :active, cast(:seenLiteral as text[]), now())
            on conflict (user_id) do update
                set active = excluded.active, seen = excluded.seen, updated_at = now()
            """, nativeQuery = true)
    void upsert(@Param("userId") UUID userId, @Param("active") boolean active,
            @Param("seenLiteral") String seenLiteral);
}
