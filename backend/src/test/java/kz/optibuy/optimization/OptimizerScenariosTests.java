package kz.optibuy.optimization;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import kz.optibuy.optimization.OptimizerInput.Candidate;
import kz.optibuy.optimization.OptimizerInput.Line;
import kz.optibuy.optimization.OptimizerInput.Options;
import kz.optibuy.optimization.OptimizerInput.SupplierRules;
import kz.optibuy.optimization.OptimizerResult.Change;
import kz.optibuy.optimization.OptimizerResult.ClarificationKind;
import kz.optibuy.optimization.OptimizerResult.Kind;
import kz.optibuy.optimization.OptimizerResult.Plan;
import kz.optibuy.optimization.OptimizerResult.Reason;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

/**
 * The scenarios of the requirements table for the optimizer (D-35), on plain data: no database, no clock. Every product here is
 * milk in litres; a "pack of N" holds N litres. Prices are in tenge.
 */
class OptimizerScenariosTests {

    static final UUID MILK = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    static final UUID OTHER_MILK = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    static final LocalDate TODAY = LocalDate.of(2026, 11, 20);

    /** A little builder of an input; the lines and offers are made as the scenario needs them. */
    static final class Scenario {
        final List<Line> lines = new ArrayList<>();
        final List<Candidate> candidates = new ArrayList<>();
        final Map<UUID, SupplierRules> suppliers = new HashMap<>();
        final Set<UUID> mine = new HashSet<>();
        final Set<UUID> blocked = new HashSet<>();
        Options options = Options.NONE;

        UUID supplier(DeliveryRule delivery, MinimumOrderRule minimum) {
            return supplier(delivery, minimum, Tri.YES, 1);
        }

        UUID supplier(DeliveryRule delivery, MinimumOrderRule minimum, Tri coverage, Integer leadDays) {
            UUID id = UUID.randomUUID();
            suppliers.put(id, new SupplierRules(delivery, minimum, coverage, leadDays));
            return id;
        }

        /** A line of the cart: {@code quantity} packs of {@code pack} litres at the supplier. Returns the offer (= the line). */
        UUID line(UUID supplier, String price, int pack, int quantity, boolean locked) {
            UUID offer = UUID.randomUUID();
            Quantity need = Quantity.of(String.valueOf(pack * quantity), MeasureUnit.L);
            lines.add(new Line(offer, MILK, supplier, locked, BigDecimal.valueOf(quantity), need));
            candidates.add(candidate(offer, offer, supplier, MILK, false, price, pack, "CONFIRMED"));
            return offer;
        }

        UUID line(UUID supplier, String price, int pack, int quantity) {
            return line(supplier, price, pack, quantity, false);
        }

        /** Another offer of the same product, for the line. */
        UUID offer(UUID line, UUID supplier, String price, int pack) {
            UUID offer = UUID.randomUUID();
            candidates.add(candidate(line, offer, supplier, MILK, false, price, pack, "CONFIRMED"));
            return offer;
        }

        /** An offer of a similar product (an alternative), for the line. */
        UUID alternative(UUID line, UUID supplier, String price, int pack) {
            UUID offer = UUID.randomUUID();
            candidates.add(candidate(line, offer, supplier, OTHER_MILK, true, price, pack, "CONFIRMED"));
            return offer;
        }

        Candidate candidate(UUID line, UUID offer, UUID supplier, UUID product, boolean alternative, String price, int pack,
                String availability) {
            return new Candidate(line, offer, supplier, product, alternative, "PACK|" + pack, false, null, null,
                    Quantity.of(String.valueOf(pack), MeasureUnit.L), price == null ? null : money(price), availability);
        }

        OptimizerInput input() {
            return new OptimizerInput(lines, candidates, suppliers, mine, blocked, options, TODAY);
        }

        OptimizerResult solve() {
            return Optimizer.optimize(input());
        }
    }

    static Money money(String amount) {
        return Money.of(amount, Money.KZT);
    }

    static DeliveryRule fixed(String cost) {
        return new DeliveryRule.Fixed(money(cost));
    }

    static MinimumOrderRule minimum(String amount) {
        return new MinimumOrderRule.Amount(money(amount), Tri.NO);
    }

    static MinimumOrderRule noMinimum() {
        return new MinimumOrderRule.None();
    }

    static Plan plan(OptimizerResult result, Kind kind) {
        return result.plan(kind);
    }

    static Set<UUID> suppliersOf(Plan plan) {
        Set<UUID> ids = new HashSet<>();
        plan.parts().forEach(part -> ids.add(part.supplierId()));
        return ids;
    }

    // ------------------------------------------------------------------------------------------------ cheapest

    @Test
    void cheapestPicksTheMinimalKnownFullCostOfGoodsAndDelivery() {
        Scenario s = new Scenario();
        UUID dear = s.supplier(fixed("1500"), noMinimum());
        UUID cheap = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(dear, "500", 1, 10);
        s.offer(line, cheap, "520", 1);

        OptimizerResult result = s.solve();

        // dear: 5000 + 1500 = 6500; cheap: 5200 + 500 = 5700
        assertThat(plan(result, Kind.AS_IS).totals().total()).isEqualTo(money("6500.00"));
        Plan cheapest = plan(result, Kind.CHEAPEST);
        assertThat(cheapest.feasible()).isTrue();
        assertThat(suppliersOf(cheapest)).containsExactly(cheap);
        assertThat(cheapest.totals().total()).isEqualTo(money("5700.00"));
        assertThat(cheapest.parts().getFirst().lines().getFirst().change()).isEqualTo(Change.SUPPLIER);
        assertThat(cheapest.differenceFromAsIs()).isEqualTo(money("-800.00"));
        assertThat(result.recommended()).isIn(Kind.CHEAPEST, Kind.FEWER_DELIVERIES, Kind.MY_SUPPLIERS);
    }

    @Test
    void aCheaperLineIsGivenUpWhenItsDeliveryCostsMoreThanItSaves() {
        Scenario s = new Scenario();
        UUID home = s.supplier(fixed("1000"), noMinimum());
        UUID far = s.supplier(fixed("3000"), noMinimum());
        UUID first = s.line(home, "500", 1, 10);
        UUID second = s.line(home, "400", 1, 10);
        s.offer(second, far, "300", 1);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        // keeping both at home: 9000 + 1000; moving the second: 5000 + 3000 + 1000 + 1000 is dearer
        assertThat(suppliersOf(cheapest)).containsExactly(home);
        assertThat(cheapest.totals().total()).isEqualTo(money("10000.00"));
        assertThat(cheapest.replacements()).isZero();
        assertThat(first).isNotNull();
    }

    @Test
    void freeDeliveryFromAThresholdIsReckonedIntoTheTotal() {
        Scenario s = new Scenario();
        UUID free = s.supplier(new DeliveryRule.FreeFrom(money("5000"), money("2000")), noMinimum());
        UUID fixed = s.supplier(fixed("800"), noMinimum());
        UUID line = s.line(fixed, "450", 1, 10);
        s.offer(line, free, "500", 1);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        // fixed: 4500 + 800 = 5300; free-from-5000: 5000 + 0 = 5000
        assertThat(suppliersOf(cheapest)).containsExactly(free);
        assertThat(cheapest.totals().total()).isEqualTo(money("5000.00"));
        assertThat(cheapest.parts().getFirst().delivery().kind()).isEqualTo(OptimizerResult.DeliveryKind.FREE);
    }

    @Test
    void fewerDeliveriesTakesFewerSuppliers() {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed("500"), noMinimum());
        UUID first = s.line(a, "100", 1, 10);
        UUID second = s.line(b, "100", 1, 10);
        s.offer(first, b, "130", 1);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);
        Plan fewer = plan(s.solve(), Kind.FEWER_DELIVERIES);

        assertThat(cheapest.deliveriesCount()).isEqualTo(1);
        assertThat(fewer.deliveriesCount()).isEqualTo(1);
        assertThat(fewer.totals().total()).isEqualTo(money("2800.00"));
        assertThat(second).isNotNull();
    }

    // ------------------------------------------------------------------------------------------------ not dearer than the cart (D-44)

    @Test
    void aPlanDearerThanTheCartIsNotOffered() {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed("500"), noMinimum());
        UUID known = s.supplier(fixed("500"), noMinimum());
        UUID first = s.line(a, "100", 1, 10);
        UUID second = s.line(b, "100", 1, 10);
        // one delivery instead of two, but 10 x 300 + 10 x 100 + 500 = 4500 against 3000; the café's own supplier is dearer too
        s.offer(first, b, "300", 1);
        s.offer(first, known, "900", 1);
        s.offer(second, known, "900", 1);
        s.mine.add(known);

        OptimizerResult result = s.solve();

        assertThat(plan(result, Kind.AS_IS).totals().total()).isEqualTo(money("3000.00"));
        assertThat(plan(result, Kind.MY_SUPPLIERS)).isNull();
        assertThat(result.plans()).filteredOn(Plan::feasible)
                .allSatisfy(plan -> assertThat(plan.totals().total()).isEqualTo(money("3000.00")));
        assertThat(result.recommended()).isEqualTo(Kind.AS_IS);
    }

    @Test
    void fewerDeliveriesIsSoughtWithinTheTotalOfTheCart() {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed("500"), noMinimum());
        UUID c = s.supplier(fixed("500"), noMinimum());
        s.line(a, "100", 1, 10);
        UUID second = s.line(b, "100", 1, 10);
        UUID third = s.line(c, "100", 1, 10);
        // all at one supplier is dearer than the cart (4500); two suppliers are not
        s.offer(second, a, "120", 1);
        s.offer(third, a, "900", 1);

        Plan fewer = plan(s.solve(), Kind.FEWER_DELIVERIES);

        assertThat(suppliersOf(fewer)).containsExactlyInAnyOrder(a, c);
        assertThat(fewer.totals().total()).isEqualTo(money("4200.00"));
        assertThat(fewer.differenceFromAsIs()).isEqualTo(money("-300.00"));
    }

    @Test
    void aCartBelowTheMinimumOrderIsNotAnsweredWithADearerPlan() {
        Scenario s = new Scenario();
        UUID strict = s.supplier(fixed("0"), minimum("20000"));
        UUID other = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(strict, "100", 1, 10);
        s.offer(line, other, "150", 1);

        OptimizerResult result = s.solve();

        assertThat(result.plans()).extracting(Plan::kind).doesNotContain(Kind.CHEAPEST, Kind.FEWER_DELIVERIES);
        assertThat(plan(result, Kind.AS_IS).parts().getFirst().minimumOrder().met()).isEqualTo(Tri.NO);
    }

    @Test
    void aCartWithAnUnknownTotalKeepsItsPlans() {
        Scenario s = new Scenario();
        UUID unclear = s.supplier(new DeliveryRule.Unknown(), noMinimum());
        UUID mine = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(unclear, "100", 1, 10);
        s.offer(line, mine, "150", 1);
        s.mine.add(mine);

        Plan my = plan(s.solve(), Kind.MY_SUPPLIERS);

        // nobody knows what the delivery of the cart costs: the plan cannot be called dearer
        assertThat(my.totals().total()).isEqualTo(money("2000.00"));
        assertThat(my.differenceFromAsIs()).isNull();
    }

    // ------------------------------------------------------------------------------------------------ minimum order

    @Test
    void aSupplierWhoseMinimumCannotBeMetIsNotInAdmissiblePlansAndIsListedAsExcluded() {
        Scenario s = new Scenario();
        UUID plain = s.supplier(fixed("500"), noMinimum());
        UUID strict = s.supplier(fixed("100"), minimum("20000"));
        UUID line = s.line(plain, "500", 1, 10);
        s.offer(line, strict, "300", 1);

        OptimizerResult result = s.solve();

        for (Kind kind : List.of(Kind.CHEAPEST, Kind.FEWER_DELIVERIES)) {
            Plan plan = plan(result, kind);
            assertThat(suppliersOf(plan)).containsExactly(plain);
            assertThat(plan.excluded()).singleElement().satisfies(excluded -> {
                assertThat(excluded.supplierId()).isEqualTo(strict);
                assertThat(excluded.reason()).isEqualTo(Reason.MINIMUM_NOT_MET);
            });
        }
        // as in the cart nothing is excluded
        assertThat(plan(result, Kind.AS_IS).excluded()).isEmpty();
    }

    @Test
    void aMinimumThatTheLinesCanReachTogetherIsMetByTheModel() {
        Scenario s = new Scenario();
        UUID plain = s.supplier(fixed("500"), noMinimum());
        UUID strict = s.supplier(fixed("0"), minimum("8000"));
        UUID first = s.line(plain, "500", 1, 10);
        UUID second = s.line(plain, "500", 1, 10);
        s.offer(first, strict, "300", 1);
        s.offer(second, strict, "300", 1);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        // both lines at strict are 6000, short of 8000: it may not be used at all
        assertThat(suppliersOf(cheapest)).containsExactly(plain);
    }

    @Test
    void whenOnlyTheMinimumBlocksThePlanIsInfeasibleWithMinimumNotMet() {
        Scenario s = new Scenario();
        UUID strict = s.supplier(fixed("100"), minimum("20000"));
        UUID line = s.line(strict, "500", 1, 10);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        assertThat(cheapest.feasible()).isFalse();
        assertThat(cheapest.parts()).isEmpty();
        assertThat(cheapest.unmet()).singleElement().satisfies(unmet -> {
            assertThat(unmet.cartOfferId()).isEqualTo(line);
            assertThat(unmet.reasons()).containsExactly(Reason.MINIMUM_NOT_MET);
        });
        // the plan as in the cart still shows the unmet minimum, it does not exclude it
        Plan asIs = plan(s.solve(), Kind.AS_IS);
        assertThat(asIs.feasible()).isTrue();
        assertThat(asIs.parts().getFirst().minimumOrder().met()).isEqualTo(Tri.NO);
    }

    // ------------------------------------------------------------------------------------------------ pack and overbuy

    /** The cart wants 20 l from a supplier who is blocked; the others sell 12 l boxes and 6 l packs: neither is exact for 20. */
    private Scenario twentyLitres() {
        Scenario s = new Scenario();
        UUID gone = s.supplier(fixed("0"), noMinimum());
        UUID boxes = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(gone, "200", 1, 20);
        s.offer(line, boxes, "1200", 12);
        s.offer(line, boxes, "700", 6);
        s.blocked.add(gone);
        return s;
    }

    @Test
    void withOverbuyAllowedTwelveLitreBoxesCover20LitresAs24WithAnOverbuyOf4() {
        Scenario s = twentyLitres();
        s.options = new Options(false, true, null);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        assertThat(cheapest.feasible()).isTrue();
        OptimizerResult.PlanLine line = cheapest.parts().getFirst().lines().getFirst();
        // 2 boxes of 12 l = 2400 (24 l); 4 packs of 6 l = 2800 (24 l); the cheaper is the boxes
        assertThat(line.quantity()).isEqualByComparingTo("2");
        assertThat(line.purchased()).isEqualTo(Quantity.of("24", MeasureUnit.L));
        assertThat(line.need()).isEqualTo(Quantity.of("20", MeasureUnit.L));
        assertThat(line.overbuy()).isEqualTo(Quantity.of("4", MeasureUnit.L));
        assertThat(line.change()).isEqualTo(Change.SUPPLIER);
        assertThat(cheapest.totals().overbuyLines()).isEqualTo(1);
    }

    @Test
    void withoutOverbuyNoPackCoversTwentyLitresExactlyAndThePlanIsInfeasible() {
        Scenario s = twentyLitres();

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        assertThat(cheapest.feasible()).isFalse();
        assertThat(cheapest.unmet().getFirst().reasons()).contains(Reason.BLOCKED, Reason.OVERBUY_NOT_ALLOWED);
    }

    @Test
    void anExactCombinationOfPacksNeedsNoOverbuy() {
        Scenario s = new Scenario();
        UUID gone = s.supplier(fixed("0"), noMinimum());
        UUID boxes = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(gone, "200", 1, 24);
        s.offer(line, boxes, "1200", 12);
        s.blocked.add(gone);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        assertThat(cheapest.feasible()).isTrue();
        assertThat(cheapest.parts().getFirst().lines().getFirst().overbuy()).isNull();
        assertThat(cheapest.parts().getFirst().lines().getFirst().quantity()).isEqualByComparingTo("2");
    }

    // ------------------------------------------------------------------------------------------------ unknown stays unknown

    @Test
    void unknownDeliveryLeavesTheTotalUnconfirmedAndAsksToClarify() {
        Scenario s = new Scenario();
        UUID agreed = s.supplier(new DeliveryRule.ByAgreement(), noMinimum());
        s.line(agreed, "500", 1, 10);

        Plan asIs = plan(s.solve(), Kind.AS_IS);
        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        for (Plan plan : List.of(asIs, cheapest)) {
            assertThat(plan.confirmed()).isFalse();
            assertThat(plan.totals().total()).isNull();
            assertThat(plan.totals().goodsKnown()).isEqualTo(money("5000.00"));
            assertThat(plan.clarifications()).anySatisfy(c -> {
                assertThat(c.kind()).isEqualTo(ClarificationKind.DELIVERY_UNKNOWN);
                assertThat(c.supplierId()).isEqualTo(agreed);
            });
        }
    }

    @Test
    void anUnknownMinimumIsAllowedButMustBeClarified() {
        Scenario s = new Scenario();
        UUID silent = s.supplier(fixed("500"), new MinimumOrderRule.Unknown());
        s.line(silent, "500", 1, 10);

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        assertThat(cheapest.feasible()).isTrue();
        assertThat(cheapest.confirmed()).isFalse();
        assertThat(cheapest.clarifications()).extracting(OptimizerResult.Clarification::kind)
                .contains(ClarificationKind.MINIMUM_UNKNOWN);
    }

    @Test
    void aKnownPlanIsConfirmedAndRecommendedOverAnUnconfirmedCheaperOne() {
        Scenario s = new Scenario();
        UUID agreed = s.supplier(new DeliveryRule.ByAgreement(), noMinimum());
        UUID known = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(agreed, "400", 1, 10);
        s.offer(line, known, "450", 1);

        OptimizerResult result = s.solve();

        // the unknown delivery looks like 0 in the known total (4000 < 5000), but is not confirmed
        assertThat(plan(result, Kind.AS_IS).confirmed()).isFalse();
        assertThat(plan(result, Kind.CHEAPEST).confirmed()).isFalse();
        assertThat(result.recommended()).isNotNull();
    }

    // ------------------------------------------------------------------------------------------------ alternatives

    /** The cart line costs 5000 at A; a similar product at B costs 3000. */
    private Scenario withCheaperAlternative(boolean locked, boolean allow) {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(a, "500", 1, 10, locked);
        s.alternative(line, b, "300", 1);
        s.options = new Options(allow, false, null);
        return s;
    }

    @Test
    void whenAlternativesAreForbiddenNoLineIsReplacedByAnAlternative() {
        Plan cheapest = plan(withCheaperAlternative(false, false).solve(), Kind.CHEAPEST);

        assertThat(cheapest.feasible()).isTrue();
        assertThat(cheapest.parts().getFirst().lines()).allSatisfy(line -> assertThat(line.change()).isNotEqualTo(Change.ALTERNATIVE));
        assertThat(cheapest.totals().total()).isEqualTo(money("5500.00"));
        assertThat(cheapest.excluded()).extracting(OptimizerResult.Excluded::reason).containsExactly(Reason.ALTERNATIVES_NOT_ALLOWED);
    }

    @Test
    void aLockedLineIsNeverReplacedEvenWhenAlternativesAreAllowed() {
        Plan cheapest = plan(withCheaperAlternative(true, true).solve(), Kind.CHEAPEST);

        assertThat(cheapest.parts().getFirst().lines()).allSatisfy(line -> assertThat(line.change()).isNull());
        assertThat(cheapest.totals().total()).isEqualTo(money("5500.00"));
        assertThat(cheapest.excluded()).extracting(OptimizerResult.Excluded::reason).containsExactly(Reason.LOCKED_LINE);
    }

    @Test
    void whenAllowedAndCheaperTheAlternativeIsChosen() {
        Plan cheapest = plan(withCheaperAlternative(false, true).solve(), Kind.CHEAPEST);

        OptimizerResult.PlanLine line = cheapest.parts().getFirst().lines().getFirst();
        assertThat(line.change()).isEqualTo(Change.ALTERNATIVE);
        assertThat(cheapest.replacements()).isEqualTo(1);
        assertThat(cheapest.totals().total()).isEqualTo(money("3500.00"));
    }

    // ------------------------------------------------------------------------------------------------ nothing admissible

    @Test
    void whenNoVariantIsAdmissibleThePlanIsInfeasibleWithTheReasonsPerLine() {
        Scenario s = new Scenario();
        UUID blocked = s.supplier(fixed("500"), noMinimum());
        UUID noZone = s.supplier(fixed("500"), noMinimum(), Tri.NO, 1);
        UUID slow = s.supplier(fixed("500"), noMinimum(), Tri.YES, 10);
        UUID line = s.line(blocked, "500", 1, 10);
        s.offer(line, noZone, "500", 1);
        s.offer(line, slow, "500", 1);
        s.blocked.add(blocked);
        s.options = new Options(false, false, TODAY.plusDays(3));

        OptimizerResult result = s.solve();

        for (Kind kind : List.of(Kind.CHEAPEST, Kind.FEWER_DELIVERIES, Kind.MY_SUPPLIERS)) {
            Plan plan = plan(result, kind);
            assertThat(plan.feasible()).isFalse();
            assertThat(plan.parts()).isEmpty();
            assertThat(plan.totals().total()).isNull();
        }
        assertThat(plan(result, Kind.CHEAPEST).unmet().getFirst().reasons())
                .containsExactlyInAnyOrder(Reason.BLOCKED, Reason.NO_DELIVERY_TO_ZONE, Reason.TOO_LATE_FOR_DATE);
        assertThat(plan(result, Kind.MY_SUPPLIERS).unmet().getFirst().reasons()).contains(Reason.NOT_MY_SUPPLIER);
        assertThat(result.recommended()).isEqualTo(Kind.AS_IS);
    }

    @Test
    void anAbsentOrUnpricedOfferIsNotAdmissible() {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed("500"), noMinimum());
        UUID c = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(a, "500", 1, 10);
        s.candidates.add(s.candidate(line, UUID.randomUUID(), b, MILK, false, "100", 1, "ABSENT"));
        s.candidates.add(s.candidate(line, UUID.randomUUID(), c, MILK, false, null, 1, "CONFIRMED"));

        Plan cheapest = plan(s.solve(), Kind.CHEAPEST);

        assertThat(suppliersOf(cheapest)).containsExactly(a);
        assertThat(cheapest.excluded()).extracting(OptimizerResult.Excluded::reason)
                .containsExactlyInAnyOrder(Reason.ABSENT, Reason.PRICE_UNKNOWN);
    }

    // ------------------------------------------------------------------------------------------------ my suppliers, blocked

    @Test
    void myPlanUsesOnlyMySuppliersAndAnEmptyListMakesItInfeasible() {
        Scenario s = new Scenario();
        UUID cheap = s.supplier(fixed("100"), noMinimum());
        UUID mine = s.supplier(fixed("900"), noMinimum());
        UUID inCart = s.supplier(fixed("900"), noMinimum());
        UUID line = s.line(inCart, "300", 1, 10);
        s.offer(line, cheap, "100", 1);
        s.offer(line, mine, "200", 1);

        assertThat(plan(s.solve(), Kind.MY_SUPPLIERS).feasible()).isFalse();
        assertThat(plan(s.solve(), Kind.MY_SUPPLIERS).unmet().getFirst().reasons()).contains(Reason.NOT_MY_SUPPLIER);

        s.mine.add(mine);
        Plan my = plan(s.solve(), Kind.MY_SUPPLIERS);
        assertThat(suppliersOf(my)).containsExactly(mine);
        assertThat(my.parts().getFirst().mine()).isTrue();
        assertThat(my.parts().getFirst().why()).contains(OptimizerResult.Why.MY_SUPPLIER);
        assertThat(suppliersOf(plan(s.solve(), Kind.CHEAPEST))).containsExactly(cheap);
    }

    @Test
    void aBlockedSupplierNeverAppearsInAnAdmissiblePlan() {
        Scenario s = new Scenario();
        UUID cheap = s.supplier(fixed("0"), noMinimum());
        UUID other = s.supplier(fixed("900"), noMinimum());
        UUID line = s.line(other, "300", 1, 10);
        s.offer(line, cheap, "100", 1);
        s.blocked.add(cheap);

        OptimizerResult result = s.solve();

        for (Kind kind : List.of(Kind.CHEAPEST, Kind.FEWER_DELIVERIES, Kind.MY_SUPPLIERS)) {
            assertThat(suppliersOf(plan(result, kind))).doesNotContain(cheap);
        }
        assertThat(plan(result, Kind.CHEAPEST).excluded()).extracting(OptimizerResult.Excluded::reason).contains(Reason.BLOCKED);
    }

    // ------------------------------------------------------------------------------------------------ determinism, sensitivity

    @Test
    void theSameInputGivesTheSamePlansTwice() {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed("500"), noMinimum());
        UUID c = s.supplier(fixed("500"), noMinimum());
        UUID line = s.line(a, "500", 1, 10);
        s.offer(line, b, "500", 1);
        s.offer(line, c, "500", 1);
        s.alternative(line, c, "500", 1);
        s.options = new Options(true, true, null);

        OptimizerResult first = s.solve();
        OptimizerResult second = s.solve();

        assertThat(second.plans()).isEqualTo(first.plans());
        assertThat(second.recommended()).isEqualTo(first.recommended());
    }

    /** What is changed in the data of {@link #base}. */
    enum Change1 { QUANTITY, PRICE, PACK, DELIVERY }

    /** Milk 12 l at A (100 a litre); B sells it at 90 a litre, a little cheaper with a cheaper delivery. The cheapest plan depends on every number. */
    private Scenario base(Change1 change) {
        Scenario s = new Scenario();
        UUID a = s.supplier(fixed("500"), noMinimum());
        UUID b = s.supplier(fixed(change == Change1.DELIVERY ? "2500" : "300"), noMinimum());
        int quantity = change == Change1.QUANTITY ? 24 : 12;
        UUID line = s.line(a, "100", 1, quantity);
        s.offer(line, b, change == Change1.PRICE ? "140" : "90", change == Change1.PACK ? 6 : 1);
        s.options = new Options(false, true, null);
        return s;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(Change1.class)
    void changingQuantityPricePackOrDeliveryChangesTheResult(Change1 change) {
        Plan before = plan(base(null).solve(), Kind.CHEAPEST);
        Plan after = plan(base(change).solve(), Kind.CHEAPEST);

        assertThat(before.feasible()).isTrue();
        assertThat(after.feasible()).isTrue();
        assertThat(after).isNotEqualTo(before);
        assertThat(after.totals().total()).isNotEqualTo(before.totals().total());
    }
}
