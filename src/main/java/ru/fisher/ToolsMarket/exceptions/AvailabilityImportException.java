package ru.fisher.ToolsMarket.exceptions;

public class AvailabilityImportException extends RuntimeException {

    public AvailabilityImportException(String message) {
        super(message);
    }

    public AvailabilityImportException(String message, Throwable cause) {
        super(message, cause);
    }
}
