package ru.fisher.ToolsMarket.supplierimport.http;

import java.io.IOException;

/** Сайт поставщика ответил ошибкой HTTP. */
public class SupplierHttpException extends IOException {

    private final int status;
    private final boolean blocked;

    public SupplierHttpException(int status, boolean blocked, String message) {
        super(message);
        this.status = status;
        this.blocked = blocked;
    }

    public int status() {
        return status;
    }

    /** 403/429: сайт закрыт от автоматических запросов, повторять и обходить защиту нельзя. */
    public boolean blocked() {
        return blocked;
    }

    /** Повторяем только сбои сервера (5xx): 4xx от повтора не исправится. */
    boolean retryable() {
        return !blocked && status >= 500;
    }
}
