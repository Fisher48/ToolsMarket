package ru.fisher.ToolsMarket.supplierimport.price;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.ImportDecision;
import ru.fisher.ToolsMarket.supplierimport.model.PriceOffer;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PricePolicyTest {

    private final PricePolicy policy = new PricePolicy(5, 5);

    private static BigDecimal rub(String value) {
        return new BigDecimal(value);
    }

    private static PriceOffer offer(String site, String price) {
        return new PriceOffer(site, "https://" + site + "/x", new BigDecimal(price));
    }

    // ---------- Существующий товар ----------

    @Test
    void equalPriceIsUnchangedEvenWithDifferentScale() {
        assertThat(policy.decideForExisting(rub("640.00"), rub("640"), true)).isEqualTo(ImportDecision.UNCHANGED);
    }

    @Test
    void lowerPriceNeedsApproval() {
        assertThat(policy.decideForExisting(rub("1000"), rub("999"), true)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    @Test
    void officialRaiseUpToThresholdIsAppliedAutomatically() {
        assertThat(policy.decideForExisting(rub("1000"), rub("1001"), true)).isEqualTo(ImportDecision.AUTO_UPDATE);
        assertThat(policy.decideForExisting(rub("1000"), rub("1050"), true)).isEqualTo(ImportDecision.AUTO_UPDATE);
    }

    @Test
    void raiseAboveThresholdNeedsApproval() {
        assertThat(policy.decideForExisting(rub("1000"), rub("1051"), true)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    @Test
    void zeroCurrentPriceNeedsApproval() {
        assertThat(policy.decideForExisting(rub("0"), rub("500"), true)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
        assertThat(policy.decideForExisting(null, rub("500"), true)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    @Test
    void unofficialPriceAlwaysNeedsApprovalEvenForSmallRaise() {
        assertThat(policy.decideForExisting(rub("1000"), rub("1010"), false)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    @Test
    void equalUnofficialPriceStillNeedsApproval() {
        assertThat(policy.decideForExisting(rub("1000"), rub("1000"), false)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    @Test
    void missingPriceNeedsManualInput() {
        assertThat(policy.decideForExisting(rub("1000"), null, true)).isEqualTo(ImportDecision.MANUAL_PRICE);
        assertThat(policy.decideForExisting(rub("1000"), rub("0"), true)).isEqualTo(ImportDecision.MANUAL_PRICE);
    }

    @Test
    void thresholdFollowsConfiguration() {
        PricePolicy strict = new PricePolicy(0, 5);

        assertThat(strict.decideForExisting(rub("1000"), rub("1001"), true)).isEqualTo(ImportDecision.NEEDS_APPROVAL);
    }

    // ---------- Новый товар ----------

    @Test
    void newProductDecisionDependsOnPriceSource() {
        assertThat(policy.decideForNew(rub("640"), true)).isEqualTo(ImportDecision.NEW);
        assertThat(policy.decideForNew(rub("640"), false)).isEqualTo(ImportDecision.NEW_NEEDS_APPROVAL);
        assertThat(policy.decideForNew(null, true)).isEqualTo(ImportDecision.MANUAL_PRICE);
    }

    // ---------- «Наибольшая цена, названная минимум 5 сайтами» ----------

    @Test
    void picksHighestPriceNamedByEnoughSites() {
        List<PriceOffer> offers = List.of(
                offer("a.ru", "900"), offer("b.ru", "900"), offer("c.ru", "900"), offer("d.ru", "900"), offer("e.ru", "900"),
                offer("f.ru", "1000"), offer("g.ru", "1000"), offer("h.ru", "1000"), offer("i.ru", "1000"), offer("j.ru", "1000"),
                offer("k.ru", "2000"), offer("l.ru", "2000"));

        assertThat(policy.priceFromOffers(offers)).hasValueSatisfying(p -> assertThat(p).isEqualByComparingTo("1000"));
    }

    @Test
    void returnsEmptyWhenNoPriceReachesTheMinimum() {
        List<PriceOffer> offers = List.of(
                offer("a.ru", "900"), offer("b.ru", "900"), offer("c.ru", "900"), offer("d.ru", "900"),
                offer("e.ru", "1000"));

        assertThat(policy.priceFromOffers(offers)).isEmpty();
    }

    @Test
    void countsOneOfferPerSite() {
        List<PriceOffer> offers = List.of(
                offer("a.ru", "900"), offer("a.ru", "900"), offer("A.ru", "900"), offer("a.ru", "900"), offer("a.ru", "900"));

        assertThat(policy.priceFromOffers(offers)).isEmpty();
    }

    @Test
    void groupsPricesRoundedToRuble() {
        List<PriceOffer> offers = List.of(
                offer("a.ru", "99.60"), offer("b.ru", "100.00"), offer("c.ru", "100.40"), offer("d.ru", "99.90"),
                offer("e.ru", "100.20"));

        assertThat(policy.priceFromOffers(offers)).hasValueSatisfying(p -> assertThat(p).isEqualByComparingTo("100"));
    }

    @Test
    void ignoresBrokenOffers() {
        List<PriceOffer> offers = new java.util.ArrayList<>();
        offers.add(null);
        offers.add(new PriceOffer(null, "u", rub("100")));
        offers.add(new PriceOffer("a.ru", "u", null));
        offers.add(new PriceOffer("b.ru", "u", rub("0")));

        assertThat(policy.priceFromOffers(offers)).isEmpty();
        assertThat(policy.priceFromOffers(List.of())).isEmpty();
        assertThat(policy.priceFromOffers(null)).isEmpty();
    }

    @Test
    void minimumFollowsConfiguration() {
        PricePolicy lenient = new PricePolicy(5, 2);

        assertThat(lenient.priceFromOffers(List.of(offer("a.ru", "500"), offer("b.ru", "500"))))
                .hasValueSatisfying(p -> assertThat(p).isEqualByComparingTo("500"));
    }
}
