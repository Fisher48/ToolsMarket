package ru.fisher.ToolsMarket.supplierimport.excel;

import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.util.List;

/**
 * Разобранная строка списка.
 *
 * @param skuCandidate      артикул для поиска; для B-модели null
 * @param modelCandidates   модели вида «SID 750-13Q»; для дублей B и для STAVR сюда первым попадает B
 * @param nameText          текст без артикула и служебного токена «rus»
 * @param status            PENDING — обрабатывать дальше; SKIPPED / SKIPPED_PART — отфильтрована
 * @param sourceSku         значение колонки B (артикул или модель)
 * @param sourceSkuIsModel  true — B является моделью: повторяется в файле или относится к STAVR
 */
public record RowCandidate(
        int rowNum,
        String rawText,
        String skuCandidate,
        List<String> modelCandidates,
        String nameText,
        Route route,
        ImportItemStatus status,
        String sourceSku,
        boolean sourceSkuIsModel) {

    public RowCandidate(int rowNum, String rawText, String skuCandidate, List<String> modelCandidates,
                        String nameText, Route route, ImportItemStatus status) {
        this(rowNum, rawText, skuCandidate, modelCandidates, nameText, route, status, null, false);
    }

    public boolean skipped() {
        return status == ImportItemStatus.SKIPPED || status == ImportItemStatus.SKIPPED_PART;
    }

    /** Копия строки с артикулом, найденным по названию в фиде поставщика. */
    public RowCandidate withSku(String sku) {
        return new RowCandidate(rowNum, rawText, sku, List.of(), nameText, route, status,
                sourceSku, sourceSkuIsModel);
    }
}
