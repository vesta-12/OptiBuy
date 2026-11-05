package kz.optibuy.shared.measure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import javax.sql.DataSource;

import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.cfg.Configuration;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.type.format.FormatMapper;
import org.hibernate.type.format.jackson.Jackson3JsonFormatMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import jakarta.persistence.EntityManagerFactory;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.money.Money;
import persistencecheck.LenientThing;
import persistencecheck.MeasureSnapshot;
import persistencecheck.SnapshotThing;

/**
 * The experiment of {@code B0-05}: does {@code @JdbcTypeCode(SqlTypes.JSON)} carry the shared values
 * through Hibernate 7 and Jackson 3 into a real PostgreSQL 18 {@code jsonb} column and back? Everything
 * runs against the database of the tests, and the table lives only as long as a test.
 * Results and advice for future snapshots are in {@code docs/development/tasks/B0-05.md}.
 */
class JsonbExperimentTests extends IntegrationTestSupport {

    private static final String TABLE = "jsonb_check_thing";

    @Autowired
    DataSource dataSource;

    @Autowired
    EntityManagerFactory applicationEntityManagerFactory;

    @Autowired
    JdbcTemplate jdbc;

    private SessionFactory open(String schemaAction) {
        Configuration configuration = new Configuration()
                .addAnnotatedClass(SnapshotThing.class)
                .setProperty(AvailableSettings.HBM2DDL_AUTO, schemaAction)
                .setProperty(AvailableSettings.GENERATE_STATISTICS, "true");
        // a DataSource instance cannot be passed as a String property
        configuration.getProperties().put(AvailableSettings.JAKARTA_NON_JTA_DATASOURCE, dataSource);
        return configuration.buildSessionFactory();
    }

    @AfterEach
    void dropTheTable() {
        jdbc.execute("drop table if exists " + TABLE);
    }

    private static MeasureSnapshot snapshot() {
        return new MeasureSnapshot(1,
                Quantity.of("20", MeasureUnit.L),
                Quantity.of("1250.000001", MeasureUnit.G),
                null,
                new PackSpec(PackKind.CRATE, 6, Quantity.of("1", MeasureUnit.L), "ящик 6 × 1 л"),
                PackSpec.of(PackKind.BAG, 1, Quantity.of("25", MeasureUnit.KG)),
                Price.known(Money.of("7200.50", "KZT"), PriceBasis.PACK),
                Price.unknown(PriceBasis.KG),
                Money.of("999999999999999.99", "KZT"),
                Tri.YES,
                Tri.UNKNOWN,
                new kz.optibuy.shared.measure.DataSource(kz.optibuy.shared.measure.DataSource.Kind.DEMO, "Демоданные", null),
                new LocalizedText("Молоко", "Сүт"),
                LocalizedText.ofRussian("Сливки"),
                List.of(Quantity.of("0.000001", MeasureUnit.ML), Quantity.of("3", MeasureUnit.BUNCH)),
                Instant.parse("2026-11-03T09:15:00.123456Z"),
                LocalDate.parse("2026-11-05"));
    }

    private static MeasureSnapshot load(SessionFactory factory) {
        return factory.fromTransaction(session -> session.find(SnapshotThing.class, 1L).payload());
    }

    private String json(String path) {
        return jdbc.queryForObject("select payload #>> '{" + path + "}' from " + TABLE + " where id = 1", String.class);
    }

    private String jsonType(String path) {
        return jdbc.queryForObject("select jsonb_typeof(payload #> '{" + path + "}') from " + TABLE + " where id = 1", String.class);
    }

    private void storeRaw(String json) {
        jdbc.update("insert into " + TABLE + " (id, payload) values (1, cast(? as jsonb))", json);
    }

    // ---------------------------------------------------------------- the mapper

    /** What decides everything else: the application and this experiment must use the same mapper. */
    @Test
    void theSelectedMapperIsJackson3InTheApplicationAndHere() {
        FormatMapper application = applicationEntityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getSessionFactoryOptions().getJsonFormatMapper();

        assertThat(application).isInstanceOf(Jackson3JsonFormatMapper.class);
        // the class alone would not show a mapper configured in the application: then this experiment would not apply
        assertThat(applicationEntityManagerFactory.getProperties()).doesNotContainKey(AvailableSettings.JSON_FORMAT_MAPPER);
        try (SessionFactory here = open("create")) {
            assertThat(((SessionFactoryImplementor) here).getSessionFactoryOptions().getJsonFormatMapper())
                    .hasSameClassAs(application);
        }
    }

    // ---------------------------------------------------------------- the whole way

    @Test
    void thePayloadSurvivesFlushClearAndReload() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> {
                session.persist(new SnapshotThing(1L, snapshot()));
                session.flush();
                session.clear();

                SnapshotThing loaded = session.find(SnapshotThing.class, 1L);
                assertThat(loaded.payload()).isEqualTo(snapshot());
            });
        }
    }

    @Test
    void theColumnIsRealJsonb() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));
        }

        assertThat(jdbc.queryForObject("select data_type from information_schema.columns where table_name = '" + TABLE
                + "' and column_name = 'payload'", String.class)).isEqualTo("jsonb");
        assertThat(jdbc.queryForObject("select pg_typeof(payload)::text from " + TABLE, String.class)).isEqualTo("jsonb");
        assertThat(jsonType("")).isEqualTo("object");
    }

    /** Asked of PostgreSQL itself: a string here is a string in the database, not in Java. */
    @Test
    void decimalsAreJsonStringsInTheDatabase() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));
        }

        assertThat(jsonType("need,value")).isEqualTo("string");
        assertThat(json("need,value")).isEqualTo("20");
        assertThat(json("needInGrams,value")).isEqualTo("1250.000001");
        assertThat(jsonType("knownPrice,amount,amount")).isEqualTo("string");
        assertThat(json("knownPrice,amount,amount")).isEqualTo("7200.50");
        assertThat(json("total,amount")).isEqualTo("999999999999999.99");
        assertThat(jsonType("lines,0,value")).isEqualTo("string");
        assertThat(json("lines,0,value")).isEqualTo("0.000001");
        // and what is a number by the contract stays one
        assertThat(jsonType("crate,innerCount")).isEqualTo("number");
        assertThat(jsonType("schemaVersion")).isEqualTo("number");
    }

    @Test
    void enumsAreTheirCodes() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));
        }

        assertThat(json("need,unit")).isEqualTo("L");
        assertThat(json("crate,kind")).isEqualTo("CRATE");
        assertThat(json("knownPrice,per")).isEqualTo("PACK");
        assertThat(json("unknownPrice,per")).isEqualTo("KG");
        assertThat(json("coverage")).isEqualTo("YES");
        assertThat(json("unknownCoverage")).isEqualTo("UNKNOWN");
        assertThat(json("source,kind")).isEqualTo("DEMO");
    }

    @Test
    void unknownsAreJsonNullsAndComeBackAsUnknown() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));

            assertThat(jsonType("unknownPrice,amount")).isEqualTo("null");
            assertThat(jsonType("nothing")).isEqualTo("null");
            assertThat(jsonType("bag,label")).isEqualTo("null");
            assertThat(jsonType("source,url")).isEqualTo("null");
            assertThat(jsonType("russianOnly,kk")).isEqualTo("null");

            MeasureSnapshot loaded = load(factory);
            assertThat(loaded.unknownPrice().isKnown()).isFalse();
            assertThat(loaded.unknownPrice().amount()).isNull();
            assertThat(loaded.nothing()).isNull();
            assertThat(loaded.russianOnly().kk()).isNull();
            assertThat(loaded.russianOnly().in(kz.optibuy.shared.i18n.ApiLanguages.KK)).isEqualTo("Сливки");
            assertThat(loaded.bothLanguages().in(kz.optibuy.shared.i18n.ApiLanguages.KK)).isEqualTo("Сүт");
            assertThat(loaded.need().add(Quantity.of("500", MeasureUnit.ML))).isEqualTo(Quantity.of("20.5", MeasureUnit.L));
            assertThat(loaded.crate().total()).isEqualTo(Quantity.of("6", MeasureUnit.L));
        }
    }

    @Test
    void theWholeColumnCanBeNull() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, null)));

            assertThat(jdbc.queryForObject("select payload is null from " + TABLE, Boolean.class)).isTrue();
            assertThat(load(factory)).isNull();
        }
    }

    @Test
    void aReplacedValueSurvivesAnotherClearAndReload() {
        MeasureSnapshot second = new MeasureSnapshot(2, Quantity.of("21.5", MeasureUnit.L), null, null, null, null,
                Price.unknown(PriceBasis.PACK), null, null, Tri.NO, null, null, null, null, List.of(), null, null);
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));

            factory.inTransaction(session -> {
                session.find(SnapshotThing.class, 1L).replacePayload(second);
                session.flush();
                session.clear();
                assertThat(session.find(SnapshotThing.class, 1L).payload()).isEqualTo(second);
            });

            assertThat(load(factory)).isEqualTo(second);
        }

        assertThat(json("schemaVersion")).isEqualTo("2");
        assertThat(json("need,value")).isEqualTo("21.5");
        assertThat(jsonType("knownPrice,amount")).isEqualTo("null");
    }

    /** Dirty checking compares the JSON type: reading must not rewrite a snapshot. */
    @Test
    void readingDoesNotWriteAnything() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));
            factory.getStatistics().clear();

            factory.inTransaction(session -> session.find(SnapshotThing.class, 1L));

            assertThat(factory.getStatistics().getEntityUpdateCount()).isZero();
            assertThat(factory.getStatistics().getEntityLoadCount()).isOne();
        }
    }

    /** A new SessionFactory stands in for a restart: nothing Hibernate kept in memory is left. */
    @Test
    void thePayloadSurvivesANewSessionFactory() {
        try (SessionFactory before = open("create")) {
            before.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));
        }

        try (SessionFactory after = open("validate")) {
            assertThat(load(after)).isEqualTo(snapshot());
        }
    }

    // ---------------------------------------------------------------- what is already in the table

    /** The cause is checked too: any failure at all would pass otherwise, even a misspelled field in the test. */
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
        "{\"need\":{\"value\":1.5,\"unit\":\"L\"}}          | A decimal must be a JSON string",
        "{\"need\":{\"value\":\"abc\",\"unit\":\"L\"}}    | Not a plain decimal number",
        "{\"need\":{\"value\":\"1\",\"unit\":\"LITRE\"}}  | No enum constant",
        "{\"need\":{\"value\":\"1\",\"unit\":0}}            | No enum constant",
        "{\"coverage\":\"MAYBE\"}                               | No enum constant",
        "{\"knownPrice\":{\"amount\":\"0\",\"per\":\"L\"}} | Money",
        "{\"knownPrice\":{\"per\":\"L\"}}                     | Missing required creator property",
        "{\"knownPrice\":{\"amount\":{\"amount\":\"-1\",\"currency\":\"KZT\"},\"per\":\"L\"}} | A price cannot be negative",
        "{\"crate\":{\"kind\":\"BOX\",\"innerCount\":6.5,\"content\":{\"value\":\"1\",\"unit\":\"L\"},\"label\":null}} | innerCount must be a whole JSON number",
    })
    void aStoredValueOutsideTheRulesFailsOnLoadAndDoesNotBecomeSomethingElse(String json, String cause) {
        try (SessionFactory factory = open("create")) {
            storeRaw(json);

            assertThatThrownBy(() -> load(factory)).hasStackTraceContaining(cause);
        }
    }

    /**
     * Production tables come from Flyway, and {@code ddl-auto: validate} checks them. So: a column made by
     * plain SQL, as a migration would, must pass the validation and work.
     */
    @Test
    void aColumnMadeByAMigrationPassesValidationAndWorks() {
        jdbc.execute("create table " + TABLE + " (id bigint primary key, payload jsonb)");

        try (SessionFactory factory = open("validate")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));

            assertThat(load(factory)).isEqualTo(snapshot());
            assertThat(jsonType("need,value")).isEqualTo("string");
        }
    }

    /** An old row misses a field that was added later: that is fine, and it reads as null. */
    @Test
    void aMissingFieldIsNull() {
        try (SessionFactory factory = open("create")) {
            storeRaw("{\"schemaVersion\":7,\"need\":{\"value\":\"1\",\"unit\":\"L\"}}");

            MeasureSnapshot loaded = load(factory);

            assertThat(loaded.schemaVersion()).isEqualTo(7);
            assertThat(loaded.need()).isEqualTo(Quantity.of("1", MeasureUnit.L));
            assertThat(loaded.crate()).isNull();
            assertThat(loaded.lines()).isNull();
        }
    }

    /** The shared types ignore fields they do not know, so adding one to them survives a rollback. */
    @Test
    void anUnknownFieldInsideASharedTypeIsIgnored() {
        try (SessionFactory factory = open("create")) {
            storeRaw("{\"schemaVersion\":7,\"need\":{\"value\":\"1\",\"unit\":\"L\",\"addedLater\":1},"
                    + "\"knownPrice\":{\"amount\":{\"amount\":\"1\",\"currency\":\"KZT\",\"addedLater\":1},\"per\":\"L\",\"addedLater\":1}}");

            MeasureSnapshot loaded = load(factory);

            assertThat(loaded.need()).isEqualTo(Quantity.of("1", MeasureUnit.L));
            assertThat(loaded.knownPrice()).isEqualTo(Price.known(Money.of("1", "KZT"), PriceBasis.L));
        }
    }

    /**
     * Hibernate builds its own mapper with the Jackson 2 defaults, not the mapper of the application. So at
     * the root of a type without the annotation, a field this code does not know (a removed field, or a
     * rollback) stops the row from loading.
     */
    @Test
    void anUnknownFieldAtTheRootFailsTheLoad() {
        try (SessionFactory factory = open("create")) {
            storeRaw("{\"schemaVersion\":7,\"addedLater\":{\"x\":1}}");

            assertThatThrownBy(() -> load(factory)).hasStackTraceContaining("Unrecognized property");
        }
    }

    /** The advice for a snapshot, proved: unknown fields are tolerated and the version is required. */
    @Test
    void aSnapshotCanBeWrittenToSurviveChangesOfItsSchema() {
        Configuration configuration = new Configuration().addAnnotatedClass(LenientThing.class)
                .setProperty(AvailableSettings.HBM2DDL_AUTO, "create");
        configuration.getProperties().put(AvailableSettings.JAKARTA_NON_JTA_DATASOURCE, dataSource);
        try (SessionFactory factory = configuration.buildSessionFactory()) {
            jdbc.update("insert into jsonb_check_lenient (id, payload) values (1, cast(? as jsonb))",
                    "{\"schemaVersion\":7,\"need\":{\"value\":\"1\",\"unit\":\"L\"},\"addedLater\":{\"x\":1}}");
            jdbc.update("insert into jsonb_check_lenient (id, payload) values (2, cast(? as jsonb))",
                    "{\"need\":{\"value\":\"1\",\"unit\":\"L\"}}");

            jdbc.update("insert into jsonb_check_lenient (id, payload) values (3, cast(? as jsonb))", "{\"schemaVersion\":null}");
            jdbc.update("insert into jsonb_check_lenient (id, payload) values (4, cast(? as jsonb))", "{\"schemaVersion\":7.9}");
            jdbc.update("insert into jsonb_check_lenient (id, payload) values (5, cast(? as jsonb))", "{\"schemaVersion\":\"7\"}");

            LenientThing.Snapshot loaded = factory.fromTransaction(session -> session.find(LenientThing.class, 1L)).payload();
            assertThat(loaded).isEqualTo(new LenientThing.Snapshot(7, Quantity.of("1", MeasureUnit.L)));
            for (long id : new long[] {2, 3, 4, 5}) {
                assertThatThrownBy(() -> factory.fromTransaction(session -> session.find(LenientThing.class, id)))
                        .as("row %d", id).hasStackTraceContaining("schemaVersion must be a whole number");
            }
        } finally {
            jdbc.execute("drop table if exists jsonb_check_lenient");
        }
    }

    /**
     * Also from the Jackson 2 defaults: a moment is written as a number, and a date as an array, unlike
     * the ISO strings of the contract. It survives the round trip, but a query or a person reading the
     * column sees something else. A snapshot should mark these fields {@code @JsonFormat(shape = STRING)}.
     */
    @Test
    void datesAreNotIsoStringsUnlessAsked() {
        try (SessionFactory factory = open("create")) {
            factory.inTransaction(session -> session.persist(new SnapshotThing(1L, snapshot())));

            assertThat(jsonType("calculatedAt")).isEqualTo("number");
            assertThat(jsonType("validUntil")).isEqualTo("array");
            assertThat(load(factory).calculatedAt()).isEqualTo(Instant.parse("2026-11-03T09:15:00.123456Z"));
            assertThat(load(factory).validUntil()).isEqualTo(LocalDate.parse("2026-11-05"));
        }
    }

    /** A field missing for a primitive has no null to become. This is why schemaVersion needs a guard. */
    @Test
    void aMissingSchemaVersionIsReadAsZero() {
        try (SessionFactory factory = open("create")) {
            storeRaw("{\"need\":{\"value\":\"1\",\"unit\":\"L\"}}");

            MeasureSnapshot loaded = load(factory);

            assertThat(loaded.schemaVersion()).isZero();
        }
    }
}
