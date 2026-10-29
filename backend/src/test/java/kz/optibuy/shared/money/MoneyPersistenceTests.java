package kz.optibuy.shared.money;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import kz.optibuy.IntegrationTestSupport;
import persistencecheck.PricedThing;

/** Money as an embeddable record: real Hibernate 7 against the real PostgreSQL 18 of the tests. */
class MoneyPersistenceTests extends IntegrationTestSupport {

    @Autowired
    DataSource dataSource;

    @Test
    void moneyIsStoredAsAmountAndCurrencyColumnsAndReadBackUnchanged() {
        Configuration configuration = new Configuration()
                .addAnnotatedClass(PricedThing.class)
                .setProperty(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        // a DataSource instance cannot be passed as a String property
        configuration.getProperties().put(AvailableSettings.JAKARTA_NON_JTA_DATASOURCE, dataSource);

        try (SessionFactory sessionFactory = configuration.buildSessionFactory()) {
            sessionFactory.inTransaction(session ->
                    session.persist(new PricedThing(1L, Money.of("1250.5", "KZT"), Money.of("99", "USD"))));

            PricedThing loaded = sessionFactory.fromTransaction(session -> session.find(PricedThing.class, 1L));
            assertThat(loaded.price()).isEqualTo(Money.of("1250.50", "KZT"));
            assertThat(loaded.deposit()).isEqualTo(Money.of("99.00", "USD"));

            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            List<Map<String, Object>> columns = jdbc.queryForList("""
                    select column_name, data_type, numeric_precision, numeric_scale, character_maximum_length
                    from information_schema.columns where table_name = 'money_check_thing' order by column_name""");
            assertThat(columns).extracting(row -> row.get("column_name"))
                    .contains("amount", "currency", "deposit_amount", "deposit_currency");
            Map<String, Object> amount = columns.stream().filter(row -> row.get("column_name").equals("amount"))
                    .findFirst().orElseThrow();
            assertThat(amount.get("data_type")).isEqualTo("numeric");
            assertThat(((Number) amount.get("numeric_precision")).intValue()).isEqualTo(19);
            assertThat(((Number) amount.get("numeric_scale")).intValue()).isEqualTo(4);
            Map<String, Object> currency = columns.stream().filter(row -> row.get("column_name").equals("currency"))
                    .findFirst().orElseThrow();
            assertThat(((Number) currency.get("character_maximum_length")).intValue()).isEqualTo(3);
        }
    }
}
