package kz.optibuy.optimization;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import kz.optibuy.optimization.PlannerInput.Candidate;
import kz.optibuy.optimization.PlannerInput.Line;
import kz.optibuy.optimization.PlannerInput.SupplierRules;
import kz.optibuy.optimization.PlannerResult.DeliveryKind;
import kz.optibuy.optimization.PlannerResult.Plan;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

class DeliveryPlannerTests {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID C = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final UUID MILK = UUID.randomUUID();
    private static final UUID SUGAR = UUID.randomUUID();
    private static final UUID OIL = UUID.randomUUID();
    private static final String UNIT = "PACK|BOTTLE|1|1|L";

    private final Map<UUID, SupplierRules> rules = new HashMap<>();
    private final List<Line> lines = new ArrayList<>();
    private final List<Candidate> candidates = new ArrayList<>();

    private static Money kzt(String amount) {
        return Money.of(amount, Money.KZT);
    }

    private static SupplierRules fixed(String cost) {
        return new SupplierRules(new DeliveryRule.Fixed(kzt(cost)), new MinimumOrderRule.None(), Tri.YES);
    }

    private UUID line(UUID supplier, UUID product, String unit, String quantity, String price) {
        UUID offer = UUID.randomUUID();
        lines.add(new Line(UUID.randomUUID(), offer, supplier, product, unit, new BigDecimal(quantity), price == null ? null : kzt(price)));
        return offer;
    }

    private UUID candidate(UUID supplier, UUID product, String unit, String price, String availability, Tri coverage) {
        UUID offer = UUID.randomUUID();
        candidates.add(new Candidate(offer, supplier, product, unit, price == null ? null : kzt(price), availability, coverage));
        return offer;
    }

    private PlannerResult plan() {
        return DeliveryPlanner.plan(new PlannerInput(lines, rules, candidates));
    }

    @Test
    void noImprovementGivesOnlyTheCartAsItIs() {
        rules.put(A, fixed("1000"));
        rules.put(B, fixed("1000"));
        line(A, MILK, UNIT, "2", "500");
        line(B, SUGAR, UNIT, "1", "700");

        PlannerResult result = plan();

        assertThat(result.fewerDeliveries()).isNull();
        assertThat(result.asIs().kind()).isEqualTo(PlannerResult.Kind.AS_IS);
        assertThat(result.asIs().deliveriesCount()).isEqualTo(2);
        assertThat(result.asIs().totals().goodsKnown()).isEqualTo(kzt("1700"));
        assertThat(result.asIs().totals().deliveryKnown()).isEqualTo(kzt("2000"));
        assertThat(result.asIs().totals().total()).isEqualTo(kzt("3700"));
        assertThat(result.asIs().replacements()).isZero();
    }

    @Test
    void threeSuppliersCanBecomeOne() {
        rules.put(A, fixed("1000"));
        rules.put(B, fixed("1000"));
        rules.put(C, fixed("1000"));
        line(A, MILK, UNIT, "1", "500");
        UUID sugarOffer = line(B, SUGAR, UNIT, "1", "600");
        line(C, OIL, UNIT, "1", "700");
        // supplier A also sells the other two, a little dearer
        UUID sugarAtA = candidate(A, SUGAR, UNIT, "650", "CONFIRMED", Tri.YES);
        UUID oilAtA = candidate(A, OIL, UNIT, "750", "UNKNOWN", Tri.YES);

        Plan fewer = plan().fewerDeliveries();

        assertThat(fewer).isNotNull();
        assertThat(fewer.kind()).isEqualTo(PlannerResult.Kind.FEWER_DELIVERIES);
        assertThat(fewer.deliveriesCount()).isEqualTo(1);
        assertThat(fewer.parts().getFirst().supplierId()).isEqualTo(A);
        assertThat(fewer.replacements()).isEqualTo(2);
        assertThat(fewer.parts().getFirst().lines()).extracting(PlannerResult.PlanLine::offerId).contains(sugarAtA, oilAtA);
        assertThat(fewer.parts().getFirst().lines()).extracting(PlannerResult.PlanLine::fromOfferId).contains(sugarOffer);
        // goods 500 + 650 + 750 + one delivery 1000, against 1800 + three deliveries
        assertThat(fewer.totals().total()).isEqualTo(kzt("2900"));
        assertThat(fewer.differenceFromAsIs()).isEqualTo(kzt("2900").subtract(kzt("4800")));
    }

    @Test
    void aLineMovesOnlyToTheSameProductAndTheSameSaleUnit() {
        rules.put(A, fixed("1000"));
        rules.put(B, fixed("1000"));
        line(A, MILK, UNIT, "1", "500");
        line(B, SUGAR, UNIT, "1", "600");
        candidate(A, SUGAR, "PACK|BOTTLE|6|1|L", "10", "CONFIRMED", Tri.YES); // another pack
        candidate(A, MILK, UNIT, "10", "CONFIRMED", Tri.YES);                     // another product than the line of B

        assertThat(plan().fewerDeliveries()).isNull();
    }

    @Test
    void absentUnknownPriceAndAZoneThatIsNotServedAreNeverAlternatives() {
        rules.put(A, fixed("1000"));
        rules.put(B, fixed("1000"));
        line(A, MILK, UNIT, "1", "500");
        line(B, SUGAR, UNIT, "1", "600");
        candidate(A, SUGAR, UNIT, "100", "ABSENT", Tri.YES);
        candidate(A, SUGAR, UNIT, null, "CONFIRMED", Tri.YES);
        candidate(A, SUGAR, UNIT, "100", "CONFIRMED", Tri.NO);

        assertThat(plan().fewerDeliveries()).isNull();
    }

    @Test
    void aZoneThatIsUnknownMayBeUsedButItsDeliveryStaysUnknown() {
        rules.put(A, new SupplierRules(new DeliveryRule.Fixed(kzt("1000")), new MinimumOrderRule.None(), Tri.UNKNOWN));
        rules.put(B, fixed("1000"));
        line(A, MILK, UNIT, "1", "500");
        line(B, SUGAR, UNIT, "1", "600");
        candidate(A, SUGAR, UNIT, "650", "CONFIRMED", Tri.UNKNOWN);

        Plan fewer = plan().fewerDeliveries();

        assertThat(fewer).isNotNull();
        assertThat(fewer.parts().getFirst().delivery().kind()).isEqualTo(DeliveryKind.UNKNOWN);
        assertThat(fewer.totals().total()).isNull();
        assertThat(fewer.differenceFromAsIs()).isNull();
    }

    @Test
    void freeFromAThresholdIsEvaluatedForTheMergedPart() {
        rules.put(A, new SupplierRules(new DeliveryRule.FreeFrom(kzt("1000"), kzt("300")), new MinimumOrderRule.None(), Tri.YES));
        rules.put(B, fixed("500"));
        line(A, MILK, UNIT, "1", "400");
        line(B, SUGAR, UNIT, "1", "700");
        candidate(A, SUGAR, UNIT, "700", "CONFIRMED", Tri.YES);

        PlannerResult result = plan();

        // as in the cart: 400 + 300 (below the threshold) and 700 + 500
        assertThat(result.asIs().totals().total()).isEqualTo(kzt("1900"));
        Plan fewer = result.fewerDeliveries();
        assertThat(fewer.parts()).hasSize(1);
        assertThat(fewer.parts().getFirst().delivery().kind()).isEqualTo(DeliveryKind.FREE);
        assertThat(fewer.totals().total()).isEqualTo(kzt("1100"));
    }

    @Test
    void anUnknownDeliveryGivesAnUnknownTotalAndNeverZero() {
        rules.put(A, new SupplierRules(new DeliveryRule.ByAgreement(), new MinimumOrderRule.Unknown(), Tri.YES));
        line(A, MILK, UNIT, "1", "500");

        Plan asIs = plan().asIs();

        assertThat(asIs.totals().total()).isNull();
        assertThat(asIs.totals().deliveryKnown()).isEqualTo(kzt("0"));
        assertThat(asIs.parts().getFirst().minimumOrder().met()).isEqualTo(Tri.UNKNOWN);
    }

    @Test
    void anUnknownPriceStaysUnknownAndANoMinimumIsNotMetByGuess() {
        rules.put(A, new SupplierRules(new DeliveryRule.Free(), new MinimumOrderRule.Amount(kzt("5000"), Tri.NO), Tri.YES));
        line(A, MILK, UNIT, "2", null);
        line(A, SUGAR, UNIT, "1", "700");

        Plan asIs = plan().asIs();

        assertThat(asIs.parts().getFirst().goodsTotal()).isNull();
        assertThat(asIs.totals().goodsKnown()).isEqualTo(kzt("700"));
        assertThat(asIs.totals().total()).isNull();
        // the missing price can only add to the goods: the minimum is not certainly missed
        assertThat(asIs.parts().getFirst().minimumOrder().met()).isEqualTo(Tri.UNKNOWN);
    }

    @Test
    void aMinimumOrderThatIsCertainlyMissedHasAShortfall() {
        rules.put(A, new SupplierRules(new DeliveryRule.Free(), new MinimumOrderRule.Amount(kzt("5000"), Tri.NO), Tri.YES));
        line(A, MILK, UNIT, "2", "500");

        var minimum = plan().asIs().parts().getFirst().minimumOrder();

        assertThat(minimum.met()).isEqualTo(Tri.NO);
        assertThat(minimum.shortfall()).isEqualTo(kzt("4000"));
    }

    @Test
    void theCheaperTotalWinsAmongSetsOfTheSameSize() {
        rules.put(A, fixed("1000"));
        rules.put(B, fixed("1000"));
        rules.put(C, fixed("1000"));
        line(A, MILK, UNIT, "1", "500");
        line(B, SUGAR, UNIT, "1", "600");
        line(C, OIL, UNIT, "1", "700");
        // B and C can each take everything; B is cheaper
        candidate(B, MILK, UNIT, "510", "CONFIRMED", Tri.YES);
        candidate(B, OIL, UNIT, "720", "CONFIRMED", Tri.YES);
        candidate(C, MILK, UNIT, "900", "CONFIRMED", Tri.YES);
        candidate(C, SUGAR, UNIT, "900", "CONFIRMED", Tri.YES);

        Plan fewer = plan().fewerDeliveries();

        assertThat(fewer.parts()).hasSize(1);
        assertThat(fewer.parts().getFirst().supplierId()).isEqualTo(B);
    }

    @Test
    void aLineWithoutAProductIsNeverMoved() {
        rules.put(A, fixed("1000"));
        rules.put(B, fixed("1000"));
        line(A, null, UNIT, "1", "500");
        line(B, SUGAR, UNIT, "1", "600");
        candidate(A, SUGAR, UNIT, "600", "CONFIRMED", Tri.YES);
        candidate(B, null, UNIT, "500", "CONFIRMED", Tri.YES);

        // B could be moved to A, but the line of A without a product cannot go to B
        Plan fewer = plan().fewerDeliveries();

        assertThat(fewer).isNotNull();
        assertThat(fewer.parts().getFirst().supplierId()).isEqualTo(A);
    }

    @Test
    void anEmptyCartHasAnEmptyPlan() {
        PlannerResult result = plan();

        assertThat(result.asIs().parts()).isEmpty();
        assertThat(result.fewerDeliveries()).isNull();
    }
}
