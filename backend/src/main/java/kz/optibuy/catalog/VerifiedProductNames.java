package kz.optibuy.catalog;

import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The names of the verified products of the catalog with their categories (D-36): ready labelled data for the classifier
 * of {@code sourcing}, which learns from them which words belong to which category. Names only: no supplier, price or
 * offer, nothing private. Unverified products are left out, like everywhere a cafe is concerned (D-32).
 */
@Service
public class VerifiedProductNames {

    /** {@code nameKk} is {@code null} until translated. */
    public record Name(String nameRu, String nameKk, UUID categoryId) {
    }

    private final JdbcTemplate jdbc;

    VerifiedProductNames(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<Name> list() {
        return jdbc.query("select name_ru, name_kk, category_id from product where review_status = 'VERIFIED'",
                (row, number) -> new Name(row.getString("name_ru"), row.getString("name_kk"), row.getObject("category_id", UUID.class)));
    }
}
