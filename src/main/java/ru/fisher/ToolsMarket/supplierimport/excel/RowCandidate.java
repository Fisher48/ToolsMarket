package ru.fisher.ToolsMarket.supplierimport.excel;

import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.util.List;

/**
 * Разобранная строка списка.
 *
 * @param skuCandidate    первый токен, если он похож на артикул; иначе null
 * @param modelCandidates модели вида «SID 750-13Q» для позиций без артикула (максимум 5)
 * @param nameText        текст без артикула и служебного токена «rus»
 * @param status          PENDING — обрабатывать дальше; SKIPPED / SKIPPED_PART — отфильтрована
 */
public record RowCandidate(
        int rowNum,
        String rawText,
        String skuCandidate,
        List<String> modelCandidates,
        String nameText,
        Route route,
        ImportItemStatus status) {

    public boolean skipped() {
        return status == ImportItemStatus.SKIPPED || status == ImportItemStatus.SKIPPED_PART;
    }
}
