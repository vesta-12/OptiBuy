package kz.optibuy.staff;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.json.JsonMapper;

/**
 * The journal of service actions (D-42). Every change that staff makes is written here in the same transaction, so a change
 * that is rolled back leaves no row. {@code details} holds the names of the changed fields and safe values: never a phone, an
 * e-mail or a password.
 */
@Service
public class StaffJournal {

    private static final int MAX_LABEL = 300;

    private final NamedParameterJdbcTemplate jdbc;
    private final JsonMapper json;

    StaffJournal(NamedParameterJdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * @param actor the staff member; {@code null} for the system itself
     * @param action {@code <ENTITY>_<VERB>}, e.g. {@code PRODUCT_MERGED}
     * @param entityType e.g. {@code PRODUCT}
     * @param label what a reader of the journal sees as the name of the entity; may be {@code null}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actor, String action, String entityType, UUID entityId, String label, Map<String, ?> details) {
        String shortLabel = label == null || label.length() <= MAX_LABEL ? label : label.substring(0, MAX_LABEL);
        jdbc.update("""
                insert into staff_action (id, at, actor_user_id, action, entity_type, entity_id, entity_label, details)
                values (:id, :at, :actor, :action, :type, :entity, :label, cast(:details as jsonb))""",
                new MapSqlParameterSource("id", UUID.randomUUID()).addValue("at", Instant.now().atOffset(ZoneOffset.UTC))
                        .addValue("actor", actor).addValue("action", action).addValue("type", entityType)
                        .addValue("entity", entityId).addValue("label", shortLabel)
                        .addValue("details", json.writeValueAsString(details)));
    }
}
