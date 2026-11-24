package kz.optibuy.analytics;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import kz.optibuy.analytics.service.AnalyticsCleanup;

/** D-40: events and ratings live 400 days, the active time of cafes and the daily facts of suppliers 3 years; the rest stays. */
class AnalyticsCleanupTests extends AnalyticsTestSupport {

    @Autowired
    private AnalyticsCleanup cleanup;

    private UUID subject(String createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into analytics_subject (id, created_at) values (?, ?::timestamptz)", id, createdAt);
        return id;
    }

    @Test
    void whatIsOlderThanItsRetentionIsDeletedAndWhatIsNotStays() throws Exception {
        UUID subject = subject(Instant.now().minusSeconds(500L * 86400).toString());
        jdbc.update("insert into analytics_event (subject_id, name, at, page, role) values (?, 'PAGE_VIEW', now() - interval '401 days', '/a', 'CAFE')", subject);
        jdbc.update("insert into analytics_event (subject_id, name, at, page, role) values (?, 'PAGE_VIEW', now() - interval '399 days', '/a', 'CAFE')", subject);
        jdbc.update("insert into app_rating (id, subject_id, rating, context, created_at) values (?, ?, 'OK', 'CHECKOUT', now() - interval '401 days')", UUID.randomUUID(), subject);
        jdbc.update("insert into app_rating (id, subject_id, rating, context, created_at) values (?, ?, 'OK', 'CHECKOUT', now() - interval '399 days')", UUID.randomUUID(), subject);
        // a pseudonym that has nothing left and is old goes with its key; one that is young stays
        UUID empty = subject(Instant.now().minusSeconds(500L * 86400).toString());
        jdbc.update("insert into analytics_subject_key (key, subject_id) values (?, ?)", new byte[] {1, 2, 3}, empty);
        UUID young = subject(Instant.now().toString());

        newSupplier();
        jdbc.update("insert into analytics_supplier_daily (supplier_id, day, cafe_organization_id, kind) values (?, current_date - 1100, ?, 'PROFILE_VIEW')", supplierId, org);
        jdbc.update("insert into analytics_supplier_daily (supplier_id, day, cafe_organization_id, kind) values (?, current_date - 1000, ?, 'PROFILE_VIEW')", supplierId, org);
        jdbc.update("insert into cafe_activity_daily (organization_id, user_id, day, area, seconds) values (?, ?, current_date - 1100, 'CART', 5)", org, owner.id());
        jdbc.update("insert into cafe_activity_daily (organization_id, user_id, day, area, seconds) values (?, ?, current_date - 1000, 'CART', 5)", org, owner.id());

        cleanup.run();

        assertThat(jdbc.queryForObject("select count(*) from analytics_event where subject_id = ?", Integer.class, subject)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from app_rating where subject_id = ?", Integer.class, subject)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from analytics_subject where id = ?", Integer.class, subject)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from analytics_subject where id = ?", Integer.class, empty)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from analytics_subject_key where subject_id = ?", Integer.class, empty)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from analytics_subject where id = ?", Integer.class, young)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from analytics_supplier_daily where supplier_id = ?", Integer.class, supplierId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from cafe_activity_daily where organization_id = ?", Integer.class, org)).isEqualTo(1);
    }
}
