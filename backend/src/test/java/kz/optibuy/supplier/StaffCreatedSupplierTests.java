package kz.optibuy.supplier;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;

import kz.optibuy.IntegrationTestSupport;
import kz.optibuy.identity.OrganizationCreatedByStaff;
import kz.optibuy.identity.OrganizationType;

/** D-42: a supplier organization that staff made has its profile, verified and published, in the transaction that made it. */
class StaffCreatedSupplierTests extends IntegrationTestSupport {

    @Autowired
    private ApplicationEventPublisher events;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private SupplierDirectory directory;

    @Test
    void aSupplierOrganizationMadeByStaffIsPublishedAndVerified() throws Exception {
        TestUser owner = registerAndLogin("staff-made-supplier");
        String name = "Поставщик " + UUID.randomUUID();
        UUID org = createOrganization(owner, name, "SUPPLIER");

        transaction.executeWithoutResult(status -> events.publishEvent(
                new OrganizationCreatedByStaff(org, OrganizationType.SUPPLIER, name, UUID.randomUUID())));

        SupplierCard card = directory.find(directory.requireOwn(org).id()).orElseThrow();
        assertThat(card.verificationStatus()).isEqualTo("VERIFIED");
        assertThat(card.published()).isTrue();
        assertThat(card.managed()).isTrue();
        assertThat(card.name()).isEqualTo(name);
        assertThat(directory.publishedIds()).contains(card.id());
    }

    @Test
    void aCafeMadeByStaffGetsNoSupplierProfile() throws Exception {
        TestUser owner = registerAndLogin("staff-made-cafe");
        UUID org = createOrganization(owner, "Кафе " + UUID.randomUUID(), "CAFE");

        transaction.executeWithoutResult(status -> events.publishEvent(
                new OrganizationCreatedByStaff(org, OrganizationType.CAFE, "Кафе", UUID.randomUUID())));

        assertThat(jdbc.queryForObject("select count(*) from supplier where organization_id = ?", Integer.class, org)).isZero();
    }

    @Test
    void aProfileThatExistsIsPublishedAndAnEventForAnythingElseDoesNothingWrong() throws Exception {
        TestUser owner = registerAndLogin("staff-made-supplier-twice");
        UUID org = createOrganization(owner, "Поставщик " + UUID.randomUUID(), "SUPPLIER");
        directory.requireOwn(org);
        OrganizationCreatedByStaff event = new OrganizationCreatedByStaff(org, OrganizationType.SUPPLIER, "x", UUID.randomUUID());

        transaction.executeWithoutResult(status -> events.publishEvent(event));
        transaction.executeWithoutResult(status -> events.publishEvent(event));

        assertThat(jdbc.queryForObject("select count(*) from supplier where organization_id = ? and verification_status = 'VERIFIED' "
                + "and published_at is not null", Integer.class, org)).isEqualTo(1);
    }
}
