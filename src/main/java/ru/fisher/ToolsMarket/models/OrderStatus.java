package ru.fisher.ToolsMarket.models;

import java.util.List;

/**
 * Статусы заказа. Единый источник правды:
 * <ul>
 *   <li>порядок статусов в enum совпадает с цепочкой переходов state machine
 *       ({@code CREATED → PROCESSING → PAID → COMPLETED});</li>
 *   <li>подписи, иконки и CSS-модификаторы берутся отсюда, а не из шаблонов —
 *       иначе бейдж статуса расходится по страницам;</li>
 *   <li>правила отмены/активности тоже живут здесь.</li>
 * </ul>
 */
public enum OrderStatus {
    CREATED, PROCESSING, PAID, COMPLETED, CANCELLED;

    /**
     * Заказ завершён — дальше никакие переходы не допустимы.
     */
    public boolean isFinal() {
        return this == COMPLETED || this == CANCELLED;
    }

    /**
     * Заказ в работе (не завершён).
     */
    public boolean isActive() {
        return !isFinal();
    }

    /**
     * Может ли заказ быть отменён в этом статусе.
     * Единый источник правды — сюда делегируют и {@code Order.canBeCancelledBy()},
     * и state machine ({@code OrderState.cancellable()}).
     */
    public boolean isCancellable() {
        return this == CREATED || this == PROCESSING || this == PAID;
    }

    /**
     * Подпись статуса для интерфейса («Создан»).
     */
    public String getTitle() {
        return switch (this) {
            case CREATED -> "Создан";
            case PROCESSING -> "В обработке";
            case PAID -> "Оплачен";
            case COMPLETED -> "Завершен";
            case CANCELLED -> "Отменен";
        };
    }

    /**
     * Подпись во множественном числе — для фильтров списка заказов («Созданы»).
     */
    public String getPluralTitle() {
        return switch (this) {
            case CREATED -> "Созданы";
            case PROCESSING -> "В обработке";
            case PAID -> "Оплачены";
            case COMPLETED -> "Завершены";
            case CANCELLED -> "Отменены";
        };
    }

    /**
     * Пояснение к шагу таймлайна.
     */
    public String getDescription() {
        return switch (this) {
            case CREATED -> "Заказ создан и ожидает обработки";
            case PROCESSING -> "Заказ обрабатывается менеджером";
            case PAID -> "Заказ оплачен клиентом";
            case COMPLETED -> "Заказ выполнен и доставлен";
            case CANCELLED -> "Заказ отменён";
        };
    }

    /**
     * Иконка статуса (bootstrap-icons).
     */
    public String getIcon() {
        return switch (this) {
            case CREATED -> "bi-plus-circle";
            case PROCESSING -> "bi-gear";
            case PAID -> "bi-credit-card";
            case COMPLETED -> "bi-check-circle";
            case CANCELLED -> "bi-x-circle";
        };
    }

    /**
     * CSS-модификатор бейджа статуса ({@code .status-badge.created}).
     */
    public String getCssModifier() {
        return switch (this) {
            case CREATED -> "created";
            case PROCESSING -> "processing";
            case PAID -> "paid";
            case COMPLETED -> "completed";
            case CANCELLED -> "cancelled";
        };
    }

    /**
     * Номер шага в цепочке статусов. {@link #CANCELLED} вне линейки ({@code -1}).
     */
    public int getStep() {
        return switch (this) {
            case CREATED -> 0;
            case PROCESSING -> 1;
            case PAID -> 2;
            case COMPLETED -> 3;
            case CANCELLED -> -1;
        };
    }

    /**
     * Достигнут ли этот шаг при указанном текущем статусе заказа.
     * Для отменённого заказа ни один шаг не считается достигнутым.
     */
    public boolean isReachedBy(OrderStatus current) {
        if (current == null || current == CANCELLED || getStep() < 0) {
            return false;
        }
        return current.getStep() >= getStep();
    }

    /**
     * Статусы в порядке цепочки переходов — для таймлайна.
     * Отменённый заказ в цепочку не входит: он показывается отдельным шагом.
     */
    public static List<OrderStatus> timeline() {
        return List.of(CREATED, PROCESSING, PAID, COMPLETED);
    }

    /**
     * Разбор статуса, пришедшего из БД или из формы.
     * Неизвестное значение не должно ронять страницу — возвращается {@code null}.
     */
    public static OrderStatus fromStorage(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OrderStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
