package ru.fisher.ToolsMarket.supplierimport;

/**
 * Ошибка ввода администратора (плохой файл, неверная цена, недопустимое действие).
 * Не {@link IllegalArgumentException}: {@code GlobalExceptionHandler} перенаправляет её в /admin/orders.
 * Контроллер импорта ловит это исключение сам и показывает текст на странице.
 */
public class ImportValidationException extends RuntimeException {

    public ImportValidationException(String message) {
        super(message);
    }
}
