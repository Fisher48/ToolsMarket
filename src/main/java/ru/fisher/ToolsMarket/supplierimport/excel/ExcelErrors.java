package ru.fisher.ToolsMarket.supplierimport.excel;

import java.util.regex.Pattern;

/** Ошибочные значения Excel в колонке B: их нельзя считать артикулом или моделью. */
final class ExcelErrors {

    private static final Pattern ERROR = Pattern.compile(
            "^#(?:NULL!|DIV/0!|VALUE!|REF!|NAME\\?|NUM!|N/A|SPILL!|CALC!|FIELD!|BLOCKED!|UNKNOWN!|"
                    + "CONNECT!|BUSY!|EXTERNAL!|GETTING_DATA)$",
            Pattern.CASE_INSENSITIVE);

    private ExcelErrors() {
    }

    static boolean isError(String value) {
        return value != null && ERROR.matcher(value.trim()).matches();
    }
}
