package ru.fisher.ToolsMarket.supplierimport.http;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Сайты, заблокировавшие автоматические запросы в текущем прогоне импорта.
 * Создаётся на один запуск: при повторной обработке источник снова проверяется.
 */
public class BlockedSources {

    private final Map<String, String> reasons = new LinkedHashMap<>();

    public boolean isBlocked(String site) {
        return reasons.containsKey(site);
    }

    public void block(String site, String reason) {
        reasons.putIfAbsent(site, reason);
    }

    public String reasonFor(String site) {
        return reasons.get(site);
    }
}
