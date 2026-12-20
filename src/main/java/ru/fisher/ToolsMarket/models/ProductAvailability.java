package ru.fisher.ToolsMarket.models;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ProductAvailability {
    IN_STOCK("В наличии", true),
    ON_ORDER("Под заказ", true),
    OUT_OF_STOCK("Нет в наличии", false);

    private final String displayName;
    private final boolean purchasable;

    public boolean isInStock() {
        return this == IN_STOCK;
    }

    public boolean isOnOrder() {
        return this == ON_ORDER;
    }

    public boolean isOutOfStock() {
        return this == OUT_OF_STOCK;
    }
}
