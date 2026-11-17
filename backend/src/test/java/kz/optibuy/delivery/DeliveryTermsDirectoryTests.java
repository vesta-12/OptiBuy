package kz.optibuy.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.measure.DataSource;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;
import kz.optibuy.supplier.SupplierDirectory;

/** What the modules above read of the delivery terms (M-03), and that the coverage of a zone follows the saved terms. */
class DeliveryTermsDirectoryTests extends IntegrationTestSupport {

    @Autowired
    private DeliveryTermsDirectory directory;

    @Autowired
    private DeliveryCoverage coverage;

    @Autowired
    private SupplierDirectory suppliers;

    @Test
    void aSupplierThatNeverFilledTheTermsHasNone() throws Exception {
        Supplier supplier = supplier("terms-none");

        assertThat(directory.termsOf(supplier.id())).isEmpty();
        assertThat(directory.termsOf(UUID.randomUUID())).isEmpty();
        assertThat(directory.termsOf(Set.of(supplier.id()))).isEmpty();
        assertThat(directory.termsOf(Set.<UUID>of())).isEmpty();
    }

    @Test
    void savedTermsAreReadWithMoneyZonesAndTimes() throws Exception {
        Supplier supplier = supplier("terms-read");
        UUID free = zone("Свободная");
        UUID fixed = zone("Фиксированная");
        UUID unknown = zone("Неизвестная");
        putTerms(supplier, Map.of(
                "zones", List.of(
                        Map.of("zoneId", free, "cost", Map.of("kind", "FREE_FROM", "threshold", money("50000.00")),
                                "leadTimeDays", 1, "deliveryDays", List.of("FRI", "MON"), "cutoffTime", "14:00"),
                        Map.of("zoneId", fixed, "cost", Map.of("kind", "FIXED", "cost", money("2500"))),
                        Map.of("zoneId", unknown)),
                "minimumOrder", Map.of("kind", "AMOUNT", "amount", money("30000"), "includesDelivery", "YES"),
                "notes", Map.of("ru", "Звоните заранее"),
                "version", 0));

        DeliveryTermsInfo info = directory.termsOf(supplier.id()).orElseThrow();

        assertThat(info.supplierId()).isEqualTo(supplier.id());
        assertThat(info.version()).isEqualTo(1);
        assertThat(info.updatedAt()).isNotNull();
        assertThat(info.source()).isEqualTo(DataSource.of(DataSource.Kind.SUPPLIER));
        assertThat(info.notes().ru()).isEqualTo("Звоните заранее");
        assertThat(info.notes().kk()).isNull();
        assertThat(info.minimumOrder()).isEqualTo(new MinimumOrderInfo("AMOUNT", Money.of(new BigDecimal("30000"), "KZT"), Tri.YES));
        assertThat(info.zones()).extracting(ZoneTermsInfo::zoneId).containsExactlyInAnyOrder(free, fixed, unknown);

        ZoneTermsInfo freeFrom = zoneOf(info, free);
        assertThat(freeFrom.costKind()).isEqualTo("FREE_FROM");
        assertThat(freeFrom.threshold()).isEqualTo(Money.of("50000.00", "KZT"));
        assertThat(freeFrom.cost()).isNull();
        assertThat(freeFrom.otherwise()).isNull();
        assertThat(freeFrom.leadTimeDays()).isEqualTo(1);
        assertThat(freeFrom.deliveryDays()).containsExactly("MON", "FRI");
        assertThat(freeFrom.cutoffTime()).isEqualTo(LocalTime.of(14, 0));

        ZoneTermsInfo fixedCost = zoneOf(info, fixed);
        assertThat(fixedCost.costKind()).isEqualTo("FIXED");
        assertThat(fixedCost.cost()).isEqualTo(Money.of("2500.00", "KZT"));
        assertThat(fixedCost.threshold()).isNull();
        assertThat(fixedCost.deliveryDays()).isNull();
        assertThat(fixedCost.cutoffTime()).isNull();

        // a rule that was not said is unknown, never free
        ZoneTermsInfo notSaid = zoneOf(info, unknown);
        assertThat(notSaid.costKind()).isEqualTo("UNKNOWN");
        assertThat(notSaid.cost()).isNull();
        assertThat(notSaid.threshold()).isNull();
        assertThat(notSaid.leadTimeDays()).isNull();
    }

    @Test
    void termsOfSeveralSuppliersAreReadTogetherAndNeverMixed() throws Exception {
        Supplier first = supplier("terms-many-1");
        Supplier second = supplier("terms-many-2");
        Supplier silent = supplier("terms-many-3");
        UUID zone = zone("Общая");
        putTerms(first, Map.of("zones", List.of(Map.of("zoneId", zone, "cost", Map.of("kind", "FREE"))),
                "minimumOrder", Map.of("kind", "NONE"), "version", 0));
        putTerms(second, Map.of("zones", List.of(Map.of("zoneId", zone, "cost", Map.of("kind", "BY_AGREEMENT"))),
                "minimumOrder", Map.of("kind", "UNKNOWN"), "version", 0));

        Map<UUID, DeliveryTermsInfo> all = directory.termsOf(Set.of(first.id(), second.id(), silent.id()));

        assertThat(all).containsOnlyKeys(first.id(), second.id());
        assertThat(zoneOf(all.get(first.id()), zone).costKind()).isEqualTo("FREE");
        assertThat(zoneOf(all.get(second.id()), zone).costKind()).isEqualTo("BY_AGREEMENT");
        assertThat(all.get(first.id()).minimumOrder()).isEqualTo(new MinimumOrderInfo("NONE", null, Tri.UNKNOWN));
        assertThat(all.get(second.id()).minimumOrder().kind()).isEqualTo("UNKNOWN");
        assertThat(all.get(first.id()).notes()).isNull();
    }

    @Test
    void aCutoffTimeIsAWallClockTimeAndNeverShiftsWithTheTimeZone() throws Exception {
        java.util.TimeZone before = java.util.TimeZone.getDefault();
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Almaty"));
        try {
            Supplier raw = supplier("cutoff-raw");
            UUID rawZone = zone("Сырая");
            jdbc.update("insert into delivery_terms (supplier_id, min_order_kind, source_kind, created_at, updated_at, version) "
                    + "values (?, 'NONE', 'SUPPLIER', now(), now(), 0)", raw.id());
            jdbc.update("insert into delivery_zone_terms (id, supplier_id, zone_id, cost_kind, cutoff_time) "
                    + "values (?, ?, ?, 'BY_AGREEMENT', '14:00')", UUID.randomUUID(), raw.id(), rawZone);

            assertThat(zoneOf(directory.termsOf(raw.id()).orElseThrow(), rawZone).cutoffTime()).isEqualTo(LocalTime.of(14, 0));

            Supplier saved = supplier("cutoff-put");
            UUID savedZone = zone("Сохранённая");
            putTerms(saved, Map.of("zones", List.of(Map.of("zoneId", savedZone, "cutoffTime", "14:00")),
                    "minimumOrder", Map.of("kind", "NONE"), "version", 0));

            assertThat(jdbc.queryForObject("select cutoff_time::text from delivery_zone_terms where supplier_id = ?",
                    String.class, saved.id())).isEqualTo("14:00:00");
            String body = body(saved.owner().client().send(HttpMethod.GET,
                    "/api/organizations/" + saved.org() + "/supplier/delivery-terms", null)
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()));
            assertThat(com.jayway.jsonpath.JsonPath.<String>read(body, "$.zones[0].cutoffTime")).isEqualTo("14:00");
        } finally {
            java.util.TimeZone.setDefault(before);
        }
    }

    @Test
    void theCoverageOfAZoneFollowsTheSavedTerms() throws Exception {
        Supplier serving = supplier("cov-yes");
        Supplier other = supplier("cov-no");
        Supplier silent = supplier("cov-unknown");
        UUID zone = zone("Покрытие");
        UUID elsewhere = zone("В другом месте");
        putTerms(serving, Map.of("zones", List.of(Map.of("zoneId", zone)), "minimumOrder", Map.of("kind", "NONE"), "version", 0));
        putTerms(other, Map.of("zones", List.of(Map.of("zoneId", elsewhere)), "minimumOrder", Map.of("kind", "NONE"), "version", 0));

        Map<UUID, Tri> result = coverage.coverage(Set.of(serving.id(), other.id(), silent.id()), zone);

        assertThat(result.get(serving.id())).isEqualTo(Tri.YES);
        assertThat(result.get(other.id())).isEqualTo(Tri.NO);
        assertThat(result.get(silent.id())).isEqualTo(Tri.UNKNOWN);
        assertThat(coverage.coverage(Set.of(serving.id()), null).get(serving.id())).isEqualTo(Tri.UNKNOWN);
    }

    // ------------------------------------------------------------------------------------------------ helpers

    private record Supplier(TestUser owner, UUID org, UUID id) {
    }

    private Supplier supplier(String label) throws Exception {
        TestUser owner = registerAndLogin(label);
        UUID org = createOrganization(owner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
        return new Supplier(owner, org, suppliers.requireOwn(org).id());
    }

    private void putTerms(Supplier supplier, Map<String, ?> body) throws Exception {
        supplier.owner().client().send(HttpMethod.PUT, "/api/organizations/" + supplier.org() + "/supplier/delivery-terms", body)
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
    }

    private UUID zone(String name) {
        return insertDeliveryZone(name + " " + UUID.randomUUID(), null, false);
    }

    private static Map<String, Object> money(String amount) {
        return Map.of("amount", amount, "currency", "KZT");
    }

    private static ZoneTermsInfo zoneOf(DeliveryTermsInfo info, UUID zoneId) {
        return info.zones().stream().filter(zone -> zone.zoneId().equals(zoneId)).findFirst().orElseThrow();
    }
}
