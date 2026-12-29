package ru.fisher.ToolsMarket.dto;

public record AvailabilityRow(int rowNumber, String text, String article) {

    public AvailabilityRow(int rowNumber, String text) {
        this(rowNumber, text, "");
    }
}
