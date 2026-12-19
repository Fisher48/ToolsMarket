package ru.fisher.ToolsMarket.supplierimport.attribute;

import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.SpecValue;
import ru.fisher.ToolsMarket.supplierimport.source.RawSpec;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpecNormalizerTest {

    private final SpecNormalizer normalizer = new SpecNormalizer();

    private NormalizedSpecs normalize(RawSpec... specs) {
        return normalizer.normalize(List.of(specs));
    }

    @Test
    void movesUnitInParenthesesIntoUnitField() {
        NormalizedSpecs result = normalize(
                new RawSpec("Масса нетто (в собранном, рабочем состоянии, но без аксессуаров) (кг)", "0,8"),
                new RawSpec("Вес рабочей части (гр)", "600"));

        assertThat(result.specs()).containsExactly(
                new SpecValue("Масса нетто (в собранном, рабочем состоянии, но без аксессуаров)", "кг", "0,8"),
                new SpecValue("Вес рабочей части", "гр", "600"));
    }

    @Test
    void movesUnitAfterCommaIntoUnitField() {
        assertThat(normalize(new RawSpec("Вес, кг", "2,5")).specs())
                .containsExactly(new SpecValue("Вес", "кг", "2,5"));
    }

    @Test
    void keepsParenthesesThatAreNotUnits() {
        NormalizedSpecs result = normalize(new RawSpec("Габариты в упаковке (ДхШхВ, см)", "35x12x3"));

        assertThat(result.specs()).containsExactly(new SpecValue("Габариты в упаковке (ДхШхВ, см)", null, "35x12x3"));
    }

    @Test
    void dropsServiceFields() {
        NormalizedSpecs result = normalize(
                new RawSpec("Ближайшее поступление (1)", "TKRU4702334 / 11.06.2026 / 1008"),
                new RawSpec("Дата создания", "2017-06-28"),
                new RawSpec("Основной штрихкод", "4603010071457"),
                new RawSpec("Путь к сертификату номенклатуры", "http://xml.sturmtools.ru/Certs/x"),
                new RawSpec("Количество на паллете", "1 440"),
                new RawSpec("Актуальная сезонность", "Молотки"),
                new RawSpec("Вид упаковки (для WB)", "ПВХ пакет(Открытый тип)"),
                new RawSpec("Материал", "сталь"));

        assertThat(result.specs()).containsExactly(new SpecValue("Материал", null, "сталь"));
    }

    @Test
    void keepsPackagingTypeThatIsNotForMarketplace() {
        assertThat(normalize(new RawSpec("Вид упаковки", "ПВХ пакет")).specs())
                .containsExactly(new SpecValue("Вид упаковки", null, "ПВХ пакет"));
    }

    @Test
    void dropsEmptyValuesAndNames() {
        NormalizedSpecs result = normalize(new RawSpec("Цвет", "  "), new RawSpec("", "x"), new RawSpec("Материал", null));

        assertThat(result.specs()).isEmpty();
    }

    @Test
    void movesMarketingAndVeryLongValuesIntoDescription() {
        String longValue = "x".repeat(1025);

        NormalizedSpecs result = normalize(
                new RawSpec("Комплектация и преимущества", "Кейс, 2 аккумулятора"),
                new RawSpec("Описание", longValue),
                new RawSpec("Материал", "сталь"));

        assertThat(result.specs()).containsExactly(new SpecValue("Материал", null, "сталь"));
        assertThat(result.extraDescription())
                .contains("Комплектация и преимущества:\nКейс, 2 аккумулятора")
                .contains("Описание:\n" + longValue);
    }

    @Test
    void secondOccurrenceOfSameNameGetsUnitOrSuffix() {
        NormalizedSpecs withUnit = normalize(new RawSpec("Мощность (л.с.)", "5"), new RawSpec("Мощность (кВт)", "3,7"));
        NormalizedSpecs withoutUnit = normalize(new RawSpec("Цвет", "красный"), new RawSpec("Цвет", "чёрный"));

        assertThat(withUnit.specs()).containsExactly(
                new SpecValue("Мощность", "л.с.", "5"),
                new SpecValue("Мощность (кВт)", "кВт", "3,7"));
        assertThat(withoutUnit.specs()).containsExactly(
                new SpecValue("Цвет", null, "красный"),
                new SpecValue("Цвет (доп.)", null, "чёрный"));
    }

    @Test
    void cleansWhitespaceColonAndNbsp() {
        NormalizedSpecs result = normalize(new RawSpec("  Материал\u00A0корпуса : ", "  алюминий\u00A0 литой "));

        assertThat(result.specs()).containsExactly(new SpecValue("Материал корпуса", null, "алюминий литой"));
    }

    @Test
    void truncatesVeryLongNames() {
        NormalizedSpecs result = normalize(new RawSpec("н".repeat(300), "значение"));

        assertThat(result.specs()).hasSize(1);
        assertThat(result.specs().get(0).name()).hasSize(SpecNormalizer.MAX_NAME_LENGTH);
    }

    @Test
    void nullListGivesEmptyResult() {
        NormalizedSpecs result = normalizer.normalize(null);

        assertThat(result.specs()).isEmpty();
        assertThat(result.extraDescription()).isEmpty();
    }

    @Test
    void stripsPipeCategorySuffixBeforeUnitExtraction() {
        NormalizedSpecs result = normalize(
                new RawSpec("Обороты, об/мин | Пилы дисковые циркулярные", "3000"),
                new RawSpec("Мощность (кВт)|Электродрели", "1,2"),
                new RawSpec("Напряжение, В | Шлифмашины", "220"));

        assertThat(result.specs()).containsExactly(
                new SpecValue("Обороты", "об/мин", "3000"),
                new SpecValue("Мощность", "кВт", "1,2"),
                new SpecValue("Напряжение", "В", "220"));
    }

    @Test
    void normalizesUnitAliases() {
        NormalizedSpecs result = normalize(
                new RawSpec("Объем двигателя (см 3)", "50"),
                new RawSpec("Объем бака (см³)", "2"),
                new RawSpec("Мощность (л.с)", "5"),
                new RawSpec("Мощность двигателя (квт)", "3,7"),
                new RawSpec("Полная мощность (ква)", "4"),
                new RawSpec("Напряжение (в)", "220"),
                new RawSpec("Емкость (а·ч)", "2"));

        assertThat(result.specs()).containsExactly(
                new SpecValue("Объем двигателя", "см3", "50"),
                new SpecValue("Объем бака", "см3", "2"),
                new SpecValue("Мощность", "л.с.", "5"),
                new SpecValue("Мощность двигателя", "кВт", "3,7"),
                new SpecValue("Полная мощность", "кВА", "4"),
                new SpecValue("Напряжение", "В", "220"),
                new SpecValue("Емкость", "Ач", "2"));
    }
}
