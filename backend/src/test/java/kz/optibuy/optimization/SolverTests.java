package kz.optibuy.optimization;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import kz.optibuy.optimization.SolverInput.Constraints;
import kz.optibuy.optimization.SolverInput.DeliveryRule;
import kz.optibuy.optimization.SolverInput.MinimumOrderRule;
import kz.optibuy.optimization.SolverInput.NeedItem;
import kz.optibuy.optimization.SolverInput.OfferInput;
import kz.optibuy.optimization.SolverInput.SupplierInput;
import kz.optibuy.optimization.SolverResult.DeliveryKind;
import kz.optibuy.optimization.SolverResult.Outcome;
import kz.optibuy.optimization.SolverResult.Reason;
import kz.optibuy.optimization.SolverResult.ReasonCode;
import kz.optibuy.optimization.SolverResult.Strategy;
import kz.optibuy.optimization.SolverResult.SupplierPartResult;
import kz.optibuy.optimization.SolverResult.Suggestion;
import kz.optibuy.optimization.SolverResult.UnknownDeliveryReason;
import kz.optibuy.optimization.SolverResult.UnknownPart;
import kz.optibuy.optimization.SolverResult.VariantResult;
import kz.optibuy.shared.measure.MeasureUnit;
import kz.optibuy.shared.measure.PackKind;
import kz.optibuy.shared.measure.PackSpec;
import kz.optibuy.shared.measure.Price;
import kz.optibuy.shared.measure.PriceBasis;
import kz.optibuy.shared.measure.Quantity;
import kz.optibuy.shared.measure.Tri;
import kz.optibuy.shared.money.Money;

class SolverTests {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 17);
    private static final UUID MILK = id(100);
    private static final UUID FLOUR = id(101);
    private static final UUID OIL = id(102);

    // ---- builders ---------------------------------------------------------------------------------------

    static UUID id(long n) {
        return new UUID(0, n);
    }

    static Money kzt(String amount) {
        return Money.of(amount, Money.KZT);
    }

    static PackSpec pack(int inner, String content, MeasureUnit unit) {
        return PackSpec.of(PackKind.PACK, inner, Quantity.of(content, unit));
    }

    static OfferInput offer(long offerId, UUID product, PackSpec pack, String packPrice) {
        return new OfferInput(id(offerId), product, null, pack, Price.known(kzt(packPrice), PriceBasis.PACK),
                OfferInput.AVAIL_CONFIRMED);
    }

    static OfferInput offerWith(long offerId, UUID product, PackSpec pack, Price price, String brand, String availability) {
        return new OfferInput(id(offerId), product, brand, pack, price, availability);
    }

    static DeliveryRule fixed(String cost) {
        return new DeliveryRule.Fixed(kzt(cost));
    }

    static MinimumOrderRule minimum(String amount) {
        return new MinimumOrderRule.Amount(kzt(amount), Tri.NO);
    }

    static SupplierInput supplier(long supplierId, DeliveryRule delivery, MinimumOrderRule min, OfferInput... offers) {
        return new SupplierInput(id(supplierId), Tri.YES, 1, delivery, min, List.of(offers));
    }

    static SupplierInput free(long supplierId, OfferInput... offers) {
        return supplier(supplierId, new DeliveryRule.Free(), new MinimumOrderRule.None(), offers);
    }

    static NeedItem need(long itemId, UUID product, String value, MeasureUnit unit, boolean allowOverbuy) {
        return new NeedItem(id(itemId), product, Quantity.of(value, unit), allowOverbuy, null, List.of());
    }

    static SolverInput input(List<NeedItem> items, List<SupplierInput> suppliers) {
        return new SolverInput(TODAY, null, items, suppliers, Constraints.none());
    }

    static SolverInput input(List<NeedItem> items, List<SupplierInput> suppliers, Constraints constraints) {
        return new SolverInput(TODAY, null, items, suppliers, constraints);
    }

    static Constraints maxSuppliers(int max) {
        return new Constraints(null, null, null, max);
    }

    private static VariantResult onlyVariant(SolverResult result) {
        assertThat(result.variants()).hasSize(1);
        return result.variants().get(0);
    }

    private static Reason reason(SolverResult result, ReasonCode code) {
        return result.reasons().stream().filter(r -> r.code() == code).findFirst()
                .orElseThrow(() -> new AssertionError("no reason " + code + " in " + result.reasons()));
    }

    // ---- T-06: packs and the full cost (synthetic QA example) -----------------------------------------

    private static SupplierInput t06SupplierA() {
        return supplier(1, fixed("2500"), minimum("10000"), offer(11, MILK, pack(12, "1", MeasureUnit.L), "7200"));
    }

    private static SupplierInput t06SupplierB() {
        return free(2, offer(21, MILK, pack(6, "1", MeasureUnit.L), "3900"));
    }

    private static SupplierInput t06SupplierBWithMinimum() {
        return supplier(2, new DeliveryRule.Free(), minimum("12000"), offer(21, MILK, pack(6, "1", MeasureUnit.L), "3900"));
    }

    @Test
    void t06SupplierAAloneNeedsTwoPacksAndTotals16900() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "20", MeasureUnit.L, true)),
                List.of(t06SupplierA(), t06SupplierBWithMinimum()),
                new Constraints(null, null, Set.of(id(2)), 1)));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        VariantResult variant = onlyVariant(result);
        SupplierPartResult part = variant.parts().get(0);
        assertThat(part.lines().get(0).packs()).isEqualTo(2);
        assertThat(part.lines().get(0).purchasedQuantity()).isEqualTo(Quantity.of("24", MeasureUnit.L));
        assertThat(variant.totals().goodsKnown()).isEqualTo(kzt("14400"));
        assertThat(variant.totals().deliveryKnown()).isEqualTo(kzt("2500"));
        assertThat(variant.totals().total()).isEqualTo(kzt("16900"));
        assertThat(variant.totals().overbuyCost()).isEqualTo(kzt("2400"));
        assertThat(part.lines().get(0).overbuy()).isEqualTo(Quantity.of("4", MeasureUnit.L));
    }

    @Test
    void t06SupplierBIsCheaperByFullTotalThoughPerLitrePriceIsHigher() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "20", MeasureUnit.L, true)),
                List.of(t06SupplierA(), t06SupplierBWithMinimum()), maxSuppliers(1)));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        VariantResult variant = onlyVariant(result);
        assertThat(variant.parts().get(0).supplierId()).isEqualTo(id(2));
        assertThat(variant.parts().get(0).lines().get(0).packs()).isEqualTo(4);
        assertThat(variant.totals().goodsKnown()).isEqualTo(kzt("15600"));
        assertThat(variant.parts().get(0).delivery().kind()).isEqualTo(DeliveryKind.FREE);
        assertThat(variant.totals().total()).isEqualTo(kzt("15600"));
        assertThat(variant.totals().total()).isEqualTo(kzt("16900").subtract(kzt("1300")));
        assertThat(variant.parts().get(0).lines().get(0).overbuy()).isEqualTo(Quantity.of("4", MeasureUnit.L));
        assertThat(variant.totals().overbuyCost()).isEqualTo(kzt("2600"));
    }

    @Test
    void t06UnknownDeliveryOfBMakesItKnownGoodsNotAConfirmedTotal() {
        SupplierInput unknownDelivery = supplier(2, new DeliveryRule.Unknown(), minimum("12000"),
                offer(21, MILK, pack(6, "1", MeasureUnit.L), "3900"));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "20", MeasureUnit.L, true)),
                List.of(unknownDelivery), maxSuppliers(1)));

        assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
        VariantResult variant = onlyVariant(result);
        assertThat(variant.totals().goodsKnown()).isEqualTo(kzt("15600"));
        assertThat(variant.totals().total()).isNull();
        assertThat(variant.preliminary()).isTrue();
        assertThat(variant.unknownParts()).containsExactly(UnknownPart.DELIVERY);
        assertThat(variant.parts().get(0).delivery().kind()).isEqualTo(DeliveryKind.UNKNOWN);
    }

    @Test
    void t06OverbuyForbiddenMeansNoVariantAndTheSolverDoesNotBuy24Litres() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "20", MeasureUnit.L, false)),
                List.of(t06SupplierA(), t06SupplierBWithMinimum()), maxSuppliers(1)));

        assertThat(result.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(result.variants()).isEmpty();
        Reason reason = reason(result, ReasonCode.OVERBUY_NOT_ALLOWED);
        assertThat(reason.suggestion()).isEqualTo(Suggestion.ALLOW_OVERBUY);
        assertThat(reason.itemIds()).containsExactly(id(1));
        assertThat(reason.supplierIds()).containsExactlyInAnyOrder(id(1), id(2));
    }

    // ---- T-01 / T-02 ---------------------------------------------------------------------------------------

    @Test
    void t01FullyKnownConditionsGiveACompleteConfirmedVariant() {
        SupplierInput a = supplier(1, fixed("1000"), new MinimumOrderRule.None(),
                offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000"),
                offer(12, FLOUR, pack(1, "10", MeasureUnit.KG), "4000"));
        SolverResult result = Solver.solve(input(List.of(
                need(1, MILK, "12", MeasureUnit.L, false), need(2, FLOUR, "20", MeasureUnit.KG, false)), List.of(a)));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        VariantResult variant = onlyVariant(result);
        assertThat(variant.preliminary()).isFalse();
        assertThat(variant.unknownParts()).isEmpty();
        assertThat(variant.uncoveredItemIds()).isEmpty();
        assertThat(variant.totals().total()).isEqualTo(kzt("15000"));
        assertThat(variant.totals().overbuyCost()).isEqualTo(Money.zero(Money.KZT));
        assertThat(result.openItemIds()).isEmpty();
    }

    @Test
    void t02KnownPriceUnknownDeliveryAndAvailabilityKeepsTheTotalUnconfirmed() {
        OfferInput unsure = offerWith(11, MILK, pack(6, "1", MeasureUnit.L),
                Price.known(kzt("3000"), PriceBasis.PACK), null, OfferInput.AVAIL_UNKNOWN);
        SupplierInput a = new SupplierInput(id(1), Tri.YES, 1, new DeliveryRule.ByAgreement(),
                new MinimumOrderRule.None(), List.of(unsure));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(a)));

        assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
        VariantResult variant = onlyVariant(result);
        assertThat(variant.totals().goodsKnown()).isEqualTo(kzt("6000"));
        assertThat(variant.totals().total()).isNull();
        assertThat(variant.preliminary()).isTrue();
        assertThat(variant.unknownParts()).containsExactlyInAnyOrder(UnknownPart.DELIVERY, UnknownPart.AVAILABILITY);
        assertThat(variant.parts().get(0).lines().get(0).availabilityConfirmed()).isFalse();
    }

    // ---- packs, overbuy, units ------------------------------------------------------------------------------

    @Test
    void packsAreWholeAndExactNeedHasNoOverbuy() {
        SolverResult exact = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(free(1, offer(11, MILK, pack(6, "1", MeasureUnit.L), "3900")))));
        assertThat(onlyVariant(exact).parts().get(0).lines().get(0).packs()).isEqualTo(2);
        assertThat(onlyVariant(exact).parts().get(0).lines().get(0).overbuy()).isNull();

        SolverResult rounded = Solver.solve(input(List.of(need(1, MILK, "13", MeasureUnit.L, true)),
                List.of(free(1, offer(11, MILK, pack(6, "1", MeasureUnit.L), "3900")))));
        assertThat(onlyVariant(rounded).parts().get(0).lines().get(0).packs()).isEqualTo(3);
    }

    @Test
    void overbuyNeedsExplicitConsent() {
        List<SupplierInput> suppliers = List.of(free(1, offer(11, MILK, pack(6, "1", MeasureUnit.L), "3900")));
        assertThat(Solver.solve(input(List.of(need(1, MILK, "5", MeasureUnit.L, false)), suppliers)).outcome())
                .isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        SolverResult allowed = Solver.solve(input(List.of(need(1, MILK, "5", MeasureUnit.L, true)), suppliers));
        assertThat(allowed.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(onlyVariant(allowed).parts().get(0).lines().get(0).overbuy()).isEqualTo(Quantity.of("1", MeasureUnit.L));
    }

    @Test
    void maxOverbuyLimitsTheExtraVolume() {
        List<SupplierInput> suppliers = List.of(free(1, offer(11, MILK, pack(12, "1", MeasureUnit.L), "7200")));
        NeedItem tooTight = new NeedItem(id(1), MILK, Quantity.of("20", MeasureUnit.L), true,
                Quantity.of("3", MeasureUnit.L), List.of());
        SolverResult refused = Solver.solve(input(List.of(tooTight), suppliers));
        assertThat(refused.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(reason(refused, ReasonCode.OVERBUY_LIMIT_EXCEEDED).itemIds()).containsExactly(id(1));

        NeedItem inMillilitres = new NeedItem(id(1), MILK, Quantity.of("20", MeasureUnit.L), true,
                Quantity.of("4000", MeasureUnit.ML), List.of());
        assertThat(Solver.solve(input(List.of(inMillilitres), suppliers)).outcome()).isEqualTo(Outcome.COMPLETE);
    }

    @Test
    void litresAndMillilitresConvertAndKilogramsAreNotMixedWithLitres() {
        SolverResult ml = Solver.solve(input(List.of(need(1, MILK, "1500", MeasureUnit.ML, true)),
                List.of(free(1, offer(11, MILK, pack(1, "1", MeasureUnit.L), "500")))));
        var line = onlyVariant(ml).parts().get(0).lines().get(0);
        assertThat(line.packs()).isEqualTo(2);
        assertThat(line.purchasedQuantity()).isEqualTo(Quantity.of("2000", MeasureUnit.ML));
        assertThat(line.overbuy()).isEqualTo(Quantity.of("500", MeasureUnit.ML));

        SolverResult mixed = Solver.solve(input(List.of(need(1, MILK, "2", MeasureUnit.L, true)),
                List.of(free(1, offer(11, MILK, pack(1, "2", MeasureUnit.KG), "500")))));
        assertThat(mixed.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(mixed.openItemIds()).containsExactly(id(1));
        assertThat(reason(mixed, ReasonCode.NO_OFFERS_FOR_ITEM).itemIds()).containsExactly(id(1));
    }

    @Test
    void pricePerUnitIsAppliedToWholePacks() {
        OfferInput perLitre = offerWith(11, MILK, pack(6, "1", MeasureUnit.L),
                Price.known(kzt("700"), PriceBasis.L), null, OfferInput.AVAIL_CONFIRMED);
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "10", MeasureUnit.L, true)),
                List.of(free(1, perLitre))));
        assertThat(onlyVariant(result).totals().goodsKnown()).isEqualTo(kzt("8400")); // 2 packs = 12 L
    }

    // ---- unknown is never zero -------------------------------------------------------------------------------

    @Test
    void unknownPriceGivesNoTotalAndIsPreliminary() {
        OfferInput noPrice = offerWith(11, MILK, pack(6, "1", MeasureUnit.L), Price.unknown(PriceBasis.PACK),
                null, OfferInput.AVAIL_CONFIRMED);
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(free(1, noPrice))));

        assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
        VariantResult variant = onlyVariant(result);
        assertThat(variant.parts().get(0).goodsTotal()).isNull();
        assertThat(variant.parts().get(0).lines().get(0).lineTotal()).isNull();
        assertThat(variant.totals().total()).isNull();
        assertThat(variant.totals().overbuyCost()).isEqualTo(Money.zero(Money.KZT));
        assertThat(variant.preliminary()).isTrue();
        assertThat(variant.unknownParts()).contains(UnknownPart.PRICE);
    }

    @Test
    void lowestStrategyPrefersKnownPricesOverAnUnknownOne() {
        OfferInput noPrice = offerWith(11, MILK, pack(6, "1", MeasureUnit.L), Price.unknown(PriceBasis.PACK),
                null, OfferInput.AVAIL_CONFIRMED);
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(free(1, noPrice), free(2, offer(21, MILK, pack(6, "1", MeasureUnit.L), "9000"))),
                maxSuppliers(1)));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(onlyVariant(result).parts().get(0).supplierId()).isEqualTo(id(2));
    }

    @Test
    void unknownPriceOfferIsUsedOnlyWhenTheSupplierHasNoKnownPriceOffer() {
        OfferInput noPrice = offerWith(11, MILK, pack(6, "1", MeasureUnit.L), Price.unknown(PriceBasis.PACK),
                null, OfferInput.AVAIL_CONFIRMED);
        SupplierInput both = free(1, noPrice, offer(12, MILK, pack(12, "1", MeasureUnit.L), "7000"));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(both)));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(onlyVariant(result).parts().get(0).lines().get(0).offerId()).isEqualTo(id(12));
    }

    @Test
    void freeFromThresholdIsFreeOnlyWhenReached() {
        DeliveryRule rule = new DeliveryRule.FreeFrom(kzt("10000"), kzt("1500"));
        SolverResult reached = Solver.solve(input(List.of(need(1, MILK, "24", MeasureUnit.L, false)),
                List.of(supplier(1, rule, new MinimumOrderRule.None(), offer(11, MILK, pack(12, "1", MeasureUnit.L), "7200")))));
        assertThat(onlyVariant(reached).parts().get(0).delivery().kind()).isEqualTo(DeliveryKind.FREE);
        assertThat(onlyVariant(reached).totals().total()).isEqualTo(kzt("14400"));

        SolverResult below = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(supplier(1, rule, new MinimumOrderRule.None(), offer(11, MILK, pack(12, "1", MeasureUnit.L), "7200")))));
        assertThat(onlyVariant(below).parts().get(0).delivery().kind()).isEqualTo(DeliveryKind.KNOWN);
        assertThat(onlyVariant(below).totals().total()).isEqualTo(kzt("8700"));

        DeliveryRule unknownBelow = new DeliveryRule.FreeFrom(kzt("10000"), null);
        SolverResult unknown = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(supplier(1, unknownBelow, new MinimumOrderRule.None(), offer(11, MILK, pack(12, "1", MeasureUnit.L), "7200")))));
        assertThat(onlyVariant(unknown).parts().get(0).delivery().kind()).isEqualTo(DeliveryKind.UNKNOWN);
        assertThat(onlyVariant(unknown).totals().total()).isNull();
    }

    @Test
    void byAgreementAndUnspecifiedDeliveryAreNeverZero() {
        for (DeliveryRule rule : List.of(new DeliveryRule.ByAgreement(), new DeliveryRule.Unknown())) {
            SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                    List.of(supplier(1, rule, new MinimumOrderRule.None(), offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000")))));
            SupplierPartResult part = onlyVariant(result).parts().get(0);
            assertThat(part.delivery().kind()).isEqualTo(DeliveryKind.UNKNOWN);
            assertThat(part.delivery().cost()).isNull();
            assertThat(part.delivery().reason()).isEqualTo(rule instanceof DeliveryRule.ByAgreement
                    ? UnknownDeliveryReason.BY_AGREEMENT : UnknownDeliveryReason.NOT_SPECIFIED);
            assertThat(part.total()).isNull();
            assertThat(onlyVariant(result).totals().total()).isNull();
        }
    }

    @Test
    void zoneUnknownKeepsTheSupplierButMakesDeliveryUnknownAndTheResultPreliminary() {
        SupplierInput a = new SupplierInput(id(1), Tri.UNKNOWN, 1, fixed("1000"), new MinimumOrderRule.None(),
                List.of(offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000")));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(a)));

        VariantResult variant = onlyVariant(result);
        assertThat(variant.preliminary()).isTrue();
        assertThat(variant.parts().get(0).delivery().reason()).isEqualTo(UnknownDeliveryReason.ZONE_UNKNOWN);
        assertThat(variant.totals().total()).isNull();
        assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
    }

    // ---- minimum order ------------------------------------------------------------------------------------------

    @Test
    void minimumOrderNotMetMakesTheSupplierInfeasible() {
        SupplierInput a = supplier(1, fixed("500"), minimum("50000"), offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000"));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(a)));

        assertThat(result.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        Reason reason = reason(result, ReasonCode.MINIMUM_ORDER_NOT_MET);
        assertThat(reason.suggestion()).isEqualTo(Suggestion.CHANGE_SUPPLIERS);
        assertThat(reason.supplierIds()).containsExactly(id(1));
    }

    @Test
    void minimumOrderFailureMovesTheChoiceToAnotherSupplier() {
        SupplierInput strict = supplier(1, new DeliveryRule.Free(), minimum("50000"), offer(11, MILK, pack(6, "1", MeasureUnit.L), "1000"));
        SupplierInput other = free(2, offer(21, MILK, pack(6, "1", MeasureUnit.L), "3000"));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(strict, other)));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(onlyVariant(result).parts().get(0).supplierId()).isEqualTo(id(2));
        assertThat(result.reasons()).isEmpty();
    }

    @Test
    void minimumOrderIncludingDeliveryCountsTheDeliveryAndUnknownMinimumStaysUnknown() {
        SupplierInput withDelivery = supplier(1, fixed("2000"),
                new MinimumOrderRule.Amount(kzt("7000"), Tri.YES), offer(11, MILK, pack(6, "1", MeasureUnit.L), "2500"));
        // goods 5000 + delivery 2000 = 7000 reaches the minimum
        SolverResult met = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(withDelivery)));
        assertThat(onlyVariant(met).parts().get(0).minimumOrder().met()).isEqualTo(Tri.YES);

        SupplierInput unknownMinimum = supplier(1, fixed("2000"), new MinimumOrderRule.Unknown(),
                offer(11, MILK, pack(6, "1", MeasureUnit.L), "2500"));
        SolverResult unknown = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(unknownMinimum)));
        assertThat(onlyVariant(unknown).parts().get(0).minimumOrder().met()).isEqualTo(Tri.UNKNOWN);
        assertThat(onlyVariant(unknown).unknownParts()).containsExactly(UnknownPart.MINIMUM_ORDER);
        assertThat(onlyVariant(unknown).totals().total()).isNull();
    }

    @Test
    void minimumOrderShortfallIsReportedByTheCheck() {
        SupplierInput a = supplier(1, new DeliveryRule.Free(), minimum("5000"), offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000"));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "6", MeasureUnit.L, false)),
                List.of(a, free(2, offer(21, MILK, pack(6, "1", MeasureUnit.L), "3500")))));
        // A is cheaper but 3000 < 5000, so B wins
        assertThat(onlyVariant(result).parts().get(0).supplierId()).isEqualTo(id(2));
    }

    // ---- eligibility -----------------------------------------------------------------------------------------------

    @Test
    void supplierOutsideTheZoneIsExcludedWithAReason() {
        SupplierInput far = new SupplierInput(id(1), Tri.NO, 1, new DeliveryRule.Free(), new MinimumOrderRule.None(),
                List.of(offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000")));
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(far)));

        assertThat(result.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(reason(result, ReasonCode.ZONE_NOT_COVERED).supplierIds()).containsExactly(id(1));
    }

    @Test
    void leadTimeIsComparedWithTheDesiredDate() {
        SupplierInput slow = new SupplierInput(id(1), Tri.YES, 5, new DeliveryRule.Free(), new MinimumOrderRule.None(),
                List.of(offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000")));
        SupplierInput fast = new SupplierInput(id(2), Tri.YES, 3, new DeliveryRule.Free(), new MinimumOrderRule.None(),
                List.of(offer(21, MILK, pack(6, "1", MeasureUnit.L), "3500")));
        LocalDate desired = TODAY.plusDays(3);
        NeedItem item = need(1, MILK, "12", MeasureUnit.L, false);

        SolverResult both = Solver.solve(new SolverInput(TODAY, desired, List.of(item), List.of(slow, fast), Constraints.none()));
        assertThat(onlyVariant(both).parts().get(0).supplierId()).isEqualTo(id(2));

        SolverResult onlySlow = Solver.solve(new SolverInput(TODAY, desired, List.of(item), List.of(slow), Constraints.none()));
        assertThat(onlySlow.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(reason(onlySlow, ReasonCode.DELIVERY_DATE_UNREACHABLE).suggestion()).isEqualTo(Suggestion.CHANGE_DATE);
    }

    @Test
    void unknownLeadTimeWithADesiredDateIsPreliminaryAndNeverReachedByDefault() {
        SupplierInput unknownLead = new SupplierInput(id(1), Tri.YES, null, new DeliveryRule.Free(), new MinimumOrderRule.None(),
                List.of(offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000")));
        NeedItem item = need(1, MILK, "12", MeasureUnit.L, false);

        SolverResult withDate = Solver.solve(new SolverInput(TODAY, TODAY.plusDays(2), List.of(item), List.of(unknownLead), Constraints.none()));
        assertThat(onlyVariant(withDate).preliminary()).isTrue();
        assertThat(withDate.outcome()).isEqualTo(Outcome.PARTIAL);

        SolverResult withoutDate = Solver.solve(new SolverInput(TODAY, null, List.of(item), List.of(unknownLead), Constraints.none()));
        assertThat(onlyVariant(withoutDate).preliminary()).isFalse();
    }

    @Test
    void excludedSupplierIsNeverUsedAndExplainedWhenItWouldHaveHadOffers() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(free(1, offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000"))),
                new Constraints(null, null, Set.of(id(1)), null)));

        assertThat(result.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(reason(result, ReasonCode.SUPPLIER_EXCLUDED).supplierIds()).containsExactly(id(1));
    }

    @Test
    void selectedOnlyModeUsesJustTheSelectedSuppliersWithOneStrategy() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)),
                List.of(free(1, offer(11, MILK, pack(6, "1", MeasureUnit.L), "1000")),
                        free(2, offer(21, MILK, pack(6, "1", MeasureUnit.L), "3000"))),
                new Constraints(Constraints.MODE_SELECTED_ONLY, Set.of(id(2)), null, null)));

        VariantResult variant = onlyVariant(result);
        assertThat(variant.parts().get(0).supplierId()).isEqualTo(id(2));
        assertThat(variant.strategies()).containsExactly(Strategy.SELECTED_SUPPLIERS_ONLY);
    }

    @Test
    void absentOfferAndBrandRequirementAreExplained() {
        OfferInput absent = offerWith(11, MILK, pack(6, "1", MeasureUnit.L), Price.known(kzt("3000"), PriceBasis.PACK),
                null, OfferInput.AVAIL_ABSENT);
        SolverResult out = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of(free(1, absent))));
        assertThat(out.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(reason(out, ReasonCode.OUT_OF_STOCK).itemIds()).containsExactly(id(1));

        OfferInput branded = offerWith(21, MILK, pack(6, "1", MeasureUnit.L), Price.known(kzt("3000"), PriceBasis.PACK),
                "Aksai", OfferInput.AVAIL_CONFIRMED);
        NeedItem wantsOther = new NeedItem(id(1), MILK, Quantity.of("12", MeasureUnit.L), false, null, List.of("Lactel"));
        SolverResult wrongBrand = Solver.solve(input(List.of(wantsOther), List.of(free(1, branded))));
        assertThat(reason(wrongBrand, ReasonCode.BRAND_REQUIREMENT).supplierIds()).containsExactly(id(1));

        NeedItem wantsAksai = new NeedItem(id(1), MILK, Quantity.of("12", MeasureUnit.L), false, null, List.of("aksai"));
        assertThat(Solver.solve(input(List.of(wantsAksai), List.of(free(1, branded)))).outcome()).isEqualTo(Outcome.COMPLETE);
    }

    @Test
    void itemNobodyOffersIsReportedAsNoOffers() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false)), List.of()));
        assertThat(result.outcome()).isEqualTo(Outcome.NO_FEASIBLE_OPTION);
        assertThat(result.variants()).isEmpty();
        assertThat(result.openItemIds()).containsExactly(id(1));
        assertThat(reason(result, ReasonCode.NO_OFFERS_FOR_ITEM).itemIds()).containsExactly(id(1));
    }

    // ---- suppliers limit and strategies ----------------------------------------------------------------------------

    private static List<SupplierInput> splitMarket() {
        // item 1 (milk): A 100, B 50;  item 2 (flour): A 300, C 100;  delivery free, no minimum
        SupplierInput a = free(1, offer(11, MILK, pack(1, "1", MeasureUnit.L), "100"), offer(12, FLOUR, pack(1, "1", MeasureUnit.KG), "300"));
        SupplierInput b = free(2, offer(21, MILK, pack(1, "1", MeasureUnit.L), "50"));
        SupplierInput c = free(3, offer(31, FLOUR, pack(1, "1", MeasureUnit.KG), "100"));
        return List.of(a, b, c);
    }

    private static List<NeedItem> milkAndFlour() {
        return List.of(need(1, MILK, "1", MeasureUnit.L, false), need(2, FLOUR, "1", MeasureUnit.KG, false));
    }

    @Test
    void lowestAndFewestSuppliersAreTwoDifferentVariantsWhenTheyDiffer() {
        SolverResult result = Solver.solve(input(milkAndFlour(), splitMarket()));

        assertThat(result.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(result.variants()).hasSize(2);
        VariantResult lowest = result.variants().get(0);
        VariantResult fewest = result.variants().get(1);
        assertThat(lowest.strategies()).containsExactly(Strategy.LOWEST_CONFIRMED_TOTAL);
        assertThat(lowest.supplierCount()).isEqualTo(2);
        assertThat(lowest.totals().total()).isEqualTo(kzt("150"));
        assertThat(fewest.strategies()).containsExactly(Strategy.FEWEST_SUPPLIERS);
        assertThat(fewest.supplierCount()).isEqualTo(1);
        assertThat(fewest.totals().total()).isEqualTo(kzt("400"));
        assertThat(fewest.differenceFrom().variantId()).isEqualTo(lowest.id());
        assertThat(fewest.differenceFrom().amount()).isEqualTo(kzt("250"));
        assertThat(lowest.differenceFrom()).isNull();
    }

    @Test
    void identicalStrategiesAreOneVariantNeverPadded() {
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "1", MeasureUnit.L, false)),
                List.of(free(1, offer(11, MILK, pack(1, "1", MeasureUnit.L), "100")),
                        free(2, offer(21, MILK, pack(1, "1", MeasureUnit.L), "150")))));

        VariantResult variant = onlyVariant(result);
        assertThat(variant.strategies()).containsExactly(Strategy.LOWEST_CONFIRMED_TOTAL, Strategy.FEWEST_SUPPLIERS);
        assertThat(variant.differenceFrom()).isNull();
    }

    @Test
    void maxSuppliersLimitsTheVariantAndTheShortfallIsExplained() {
        List<SupplierInput> only = List.of(
                free(2, offer(21, MILK, pack(1, "1", MeasureUnit.L), "50")),
                free(3, offer(31, FLOUR, pack(1, "1", MeasureUnit.KG), "100")));
        SolverResult limited = Solver.solve(input(milkAndFlour(), only, maxSuppliers(1)));

        assertThat(limited.outcome()).isEqualTo(Outcome.PARTIAL);
        VariantResult variant = onlyVariant(limited);
        assertThat(variant.supplierCount()).isEqualTo(1);
        assertThat(variant.uncoveredItemIds()).hasSize(1);
        Reason reason = reason(limited, ReasonCode.MAX_SUPPLIERS_EXCEEDED);
        assertThat(reason.suggestion()).isEqualTo(Suggestion.RAISE_MAX_SUPPLIERS);
        assertThat(reason.supplierIds()).containsExactlyInAnyOrder(id(2), id(3));
        assertThat(reason.itemIds()).isEqualTo(variant.uncoveredItemIds());

        SolverResult raised = Solver.solve(input(milkAndFlour(), only, maxSuppliers(2)));
        assertThat(raised.outcome()).isEqualTo(Outcome.COMPLETE);
        assertThat(onlyVariant(raised).supplierCount()).isEqualTo(2);
    }

    @Test
    void customItemStaysOpenAndMakesTheResultPartial() {
        NeedItem custom = new NeedItem(id(9), null, Quantity.of("3", MeasureUnit.PCS), false, null, List.of());
        SolverResult result = Solver.solve(input(List.of(need(1, MILK, "12", MeasureUnit.L, false), custom),
                List.of(free(1, offer(11, MILK, pack(6, "1", MeasureUnit.L), "3000")))));

        assertThat(result.outcome()).isEqualTo(Outcome.PARTIAL);
        assertThat(result.openItemIds()).containsExactly(id(9));
        assertThat(onlyVariant(result).uncoveredItemIds()).containsExactly(id(9));
    }

    // ---- determinism and performance ----------------------------------------------------------------------------

    @Test
    void sameInputGivesEqualResults() {
        SolverInput in = input(milkAndFlour(), splitMarket());
        assertThat(Solver.solve(in)).isEqualTo(Solver.solve(in));
    }

    @Test
    void supplierOrderInTheInputDoesNotChangeTheResult() {
        List<SupplierInput> market = new ArrayList<>(splitMarket());
        SolverResult forward = Solver.solve(input(milkAndFlour(), market));
        java.util.Collections.reverse(market);
        assertThat(Solver.solve(input(milkAndFlour(), market))).isEqualTo(forward);
    }

    @Test
    void thirtyItemsAndTenSuppliersSolveQuickly() {
        List<NeedItem> items = new ArrayList<>();
        List<UUID> products = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            UUID product = id(1000 + i);
            products.add(product);
            items.add(need(i + 1, product, String.valueOf(10 + i), MeasureUnit.KG, true));
        }
        List<SupplierInput> suppliers = new ArrayList<>();
        for (int s = 0; s < 10; s++) {
            List<OfferInput> offers = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                if ((i + s) % 3 == 0 || s < 3) {
                    for (int k = 1; k <= 3; k++) {
                        offers.add(offer(10_000L + s * 1000L + i * 10L + k, products.get(i),
                                pack(1, String.valueOf(5 * k), MeasureUnit.KG), String.valueOf(900 * k + s * 40 + i)));
                    }
                }
            }
            suppliers.add(supplier(s + 1, fixed(String.valueOf(500 + s * 100)), minimum("3000"),
                    offers.toArray(OfferInput[]::new)));
        }

        long started = System.nanoTime();
        SolverResult result = Solver.solve(input(items, suppliers));
        long millis = (System.nanoTime() - started) / 1_000_000;
        System.out.println("Solver 30 items x 10 suppliers x ~3 offers: " + millis + " ms, outcome " + result.outcome()
                + ", variants " + result.variants().size());

        assertThat(millis).isLessThan(5000);
        assertThat(result.variants()).isNotEmpty();
    }
}
