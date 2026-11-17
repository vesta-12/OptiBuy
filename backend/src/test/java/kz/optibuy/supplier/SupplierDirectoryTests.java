package kz.optibuy.supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.shared.api.ApiException;
import kz.optibuy.shared.measure.DataSource;

/** The supplier directory for the modules above (M-03): cards, the published ones, and the profile of the own organization. */
class SupplierDirectoryTests extends IntegrationTestSupport {

    @Autowired
    private SupplierDirectory directory;

    @Test
    void requireOwnMakesTheManagedProfileOnceAndReadsItAfter() throws Exception {
        TestUser owner = registerAndLogin("dir-own");
        String name = "Поставщик " + UUID.randomUUID();
        UUID org = createOrganization(owner, name, "SUPPLIER");

        OwnSupplier first = directory.requireOwn(org);
        OwnSupplier second = directory.requireOwn(org);

        assertThat(first.id()).isEqualTo(second.id());
        assertThat(first.verified()).isFalse();
        assertThat(first.published()).isFalse();
        SupplierCard card = directory.find(first.id()).orElseThrow();
        assertThat(card.managed()).isTrue();
        assertThat(card.organizationId()).isEqualTo(org);
        assertThat(card.name()).isEqualTo(name);
        assertThat(card.verificationStatus()).isEqualTo("UNVERIFIED");
        assertThat(card.published()).isFalse();
        assertThat(card.description()).isNull();
        assertThat(card.contacts()).isEmpty();
        assertThat(card.categoryIds()).isEmpty();
        assertThat(card.source()).isEqualTo(DataSource.of(DataSource.Kind.SUPPLIER));
        assertThat(card.isDemo()).isFalse();
        assertThat(card.updatedAt()).isNotNull();
    }

    @Test
    void requireOwnRefusesACafe() throws Exception {
        TestUser owner = registerAndLogin("dir-cafe");
        UUID cafe = createOrganization(owner, "Кафе " + UUID.randomUUID(), "CAFE");

        assertThatThrownBy(() -> directory.requireOwn(cafe)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getStatus().value()).isEqualTo(404));
        assertThatThrownBy(() -> directory.requireOwn(UUID.randomUUID())).isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForObject("select count(*) from supplier where organization_id = ?", Integer.class, cafe)).isZero();
    }

    @Test
    void publishedHoldsOnlyThePublishedProfilesWithTheirData() throws Exception {
        TestUser owner = registerAndLogin("dir-published");
        UUID org = createOrganization(owner, "Опубликованный " + UUID.randomUUID(), "SUPPLIER");
        UUID category = insertCategory(null, "cat-" + UUID.randomUUID(), "Категория " + UUID.randomUUID(), null, 0, "[]", false);
        owner.client().get("/api/organizations/" + org + "/supplier/profile");
        owner.client().patch("/api/organizations/" + org + "/supplier/profile", Map.of(
                "description", Map.of("ru", "Свежие овощи", "kk", "Жаңа көкөніс"),
                "categoryIds", List.of(category),
                "contacts", List.of(Map.of("kind", "PHONE", "value", "+77010000001", "preferred", true)),
                "version", 0));
        UUID draft = directory.requireOwn(org).id();
        UUID other = createUnpublished();

        assertThat(directory.published()).extracting(SupplierCard::id).doesNotContain(draft, other);
        assertThat(directory.publishedIds()).doesNotContain(draft, other);

        jdbc.update("update supplier set verification_status = 'VERIFIED', published_at = now() where organization_id = "
                + "(select id from organization where id = ?)", org);

        SupplierCard card = directory.published().stream().filter(c -> c.id().equals(draft)).findFirst().orElseThrow();
        assertThat(card.published()).isTrue();
        assertThat(card.verificationStatus()).isEqualTo("VERIFIED");
        assertThat(card.description().ru()).isEqualTo("Свежие овощи");
        assertThat(card.description().kk()).isEqualTo("Жаңа көкөніс");
        assertThat(card.categoryIds()).containsExactly(category);
        assertThat(card.contacts()).containsExactly(new SupplierContact("PHONE", "+77010000001", null, true));
        assertThat(directory.publishedIds()).contains(draft).doesNotContain(other);
        assertThat(directory.requireOwn(org)).isEqualTo(new OwnSupplier(draft, true, true));
    }

    @Test
    void findAllReturnsTheKnownIdsAndSkipsTheRest() throws Exception {
        UUID a = createUnpublished();
        UUID b = createUnpublished();
        UUID missing = UUID.randomUUID();

        Map<UUID, SupplierCard> found = directory.findAll(Set.of(a, b, missing));

        assertThat(found).containsOnlyKeys(a, b);
        assertThat(found.get(a).id()).isEqualTo(a);
        assertThat(directory.findAll(Set.of())).isEmpty();
        assertThat(directory.find(missing)).isEmpty();
        assertThat(directory.find(a)).isPresent();
    }

    @Test
    void anUnmanagedProfileHasNoOrganization() {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into supplier (id, name, bin, contacts, verification_status, published_at, source_kind, source_label, "
                + "is_demo, created_at, updated_at, version) values (?, 'Профиль оператора', '123456789012', '[]'::jsonb, "
                + "'UNVERIFIED', now(), 'OPERATOR', 'Каталог', true, now(), now(), 0)", id);

        SupplierCard card = directory.find(id).orElseThrow();

        assertThat(card.managed()).isFalse();
        assertThat(card.organizationId()).isNull();
        assertThat(card.bin()).isEqualTo("123456789012");
        assertThat(card.isDemo()).isTrue();
        assertThat(card.source()).isEqualTo(new DataSource(DataSource.Kind.OPERATOR, "Каталог", null));
        assertThat(directory.publishedIds()).contains(id);
    }

    private UUID createUnpublished() throws Exception {
        TestUser owner = registerAndLogin("dir-other");
        UUID org = createOrganization(owner, "Другой " + UUID.randomUUID(), "SUPPLIER");
        return directory.requireOwn(org).id();
    }
}
