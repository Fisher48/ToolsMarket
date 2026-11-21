package ru.fisher.ToolsMarket.supplierimport.price;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.supplierimport.model.ImportDecision;
import ru.fisher.ToolsMarket.supplierimport.model.PriceOffer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Правила согласования цены.
 * <ul>
 *   <li>цена совпала с нашей — менять нечего;</li>
 *   <li>цена с официального сайта выросла не более чем на {@code autoRaisePercent} % — обновляется сама;</li>
 *   <li>снижение, рост сверх порога, нулевая текущая цена и любая неофициальная цена — на согласование;</li>
 *   <li>цены нет — ручной ввод.</li>
 * </ul>
 */
@Component
public class PricePolicy {

    private final int autoRaisePercent;
    private final int minPriceMatches;

    public PricePolicy(@Value("${app.supplier-import.auto-raise-percent:5}") int autoRaisePercent,
                       @Value("${app.supplier-import.min-price-matches:5}") int minPriceMatches) {
        this.autoRaisePercent = autoRaisePercent;
        this.minPriceMatches = minPriceMatches;
    }

    /**
     * @param current цена товара у нас
     * @param found   найденная цена
     * @param official true — цена с официального сайта бренда; false — с чужого сайта или из поиска
     */
    public ImportDecision decideForExisting(BigDecimal current, BigDecimal found, boolean official) {
        if (found == null || found.signum() <= 0) {
            return ImportDecision.MANUAL_PRICE;
        }
        if (current != null && current.compareTo(found) == 0) {
            return ImportDecision.UNCHANGED;
        }
        if (!official || current == null || current.signum() <= 0) {
            return ImportDecision.NEEDS_APPROVAL;
        }
        if (found.compareTo(current) < 0) {
            return ImportDecision.NEEDS_APPROVAL;
        }
        BigDecimal limit = current
                .multiply(BigDecimal.valueOf(100L + autoRaisePercent))
                .divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP);
        return found.compareTo(limit) <= 0 ? ImportDecision.AUTO_UPDATE : ImportDecision.NEEDS_APPROVAL;
    }

    public ImportDecision decideForNew(BigDecimal found, boolean official) {
        if (found == null || found.signum() <= 0) {
            return ImportDecision.MANUAL_PRICE;
        }
        return official ? ImportDecision.NEW : ImportDecision.NEW_NEEDS_APPROVAL;
    }

    /**
     * Наибольшая цена, которую назвали минимум {@code minPriceMatches} разных сайтов.
     * Цены сравниваются после округления до рубля; от одного сайта учитывается одно предложение.
     */
    public Optional<BigDecimal> priceFromOffers(List<PriceOffer> offers) {
        if (offers == null || offers.isEmpty()) {
            return Optional.empty();
        }
        Map<String, BigDecimal> firstOfferPerSite = new LinkedHashMap<>();
        for (PriceOffer offer : offers) {
            if (offer == null || offer.site() == null || offer.price() == null || offer.price().signum() <= 0) {
                continue;
            }
            firstOfferPerSite.putIfAbsent(offer.site().toLowerCase(Locale.ROOT), offer.price());
        }
        Map<BigDecimal, Integer> sitesPerPrice = new HashMap<>();
        for (BigDecimal price : firstOfferPerSite.values()) {
            sitesPerPrice.merge(price.setScale(0, RoundingMode.HALF_UP), 1, Integer::sum);
        }
        return sitesPerPrice.entrySet().stream()
                .filter(e -> e.getValue() >= minPriceMatches)
                .map(Map.Entry::getKey)
                .max(Comparator.naturalOrder());
    }
}
