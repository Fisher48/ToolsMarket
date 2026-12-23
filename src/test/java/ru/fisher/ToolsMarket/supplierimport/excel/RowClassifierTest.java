package ru.fisher.ToolsMarket.supplierimport.excel;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.fisher.ToolsMarket.supplierimport.model.ImportItemStatus;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import static org.assertj.core.api.Assertions.assertThat;

/** Строки взяты из AllProducts.xlsx (кроме помеченных «синтетика»). */
class RowClassifierTest {

    private final RowClassifier classifier = new RowClassifier();

    private RowCandidate classify(String text) {
        return classifier.classify(1, text);
    }

    // ---------- Стоп-слова ----------

    @ParameterizedTest
    @ValueSource(strings = {
            "00003503502 ФИЛЬТР ТОПЛИВНЫЙ  FS-36,130,310,550,HT-75,BR-500  FARMERTEC,T2012A,FARMERTEC",
            "AS908C FINWHALE Фильтр салона (угольный) / ASX (08-) / Lancer X (08-)",
            "IGP 1500012 фильтр воздушный GX340, 390",
            "VC7360-HF HEPA фильтр для пылесоса VC7360, 180х130мм, вн.диам. 150мм Sturm!",
            "5240100 Щетка угольная для болгарки Sturm!",          // синтетика
            "ST1234 Саморез кровельный 4.8х35 мм",                  // синтетика
            "AN1000 Анкер клиновой М10х100",                        // синтетика
            "UG2000 Уголок крепёжный 40х40"                         // синтетика
    })
    void skipsWhenProductTypeIsStopWord(String text) {
        assertThat(classify(text).status()).isEqualTo(ImportItemStatus.SKIPPED);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ID2145P Дрель шуруповерт Sturm!, \"Проф\", 450Вт,45НМ,0-400/0-1600,патр 10мм,23+1,SoftTouch,шн 4м",
            "AW91A5WH Маска сварщика \"Хамелеон\" 93x43мм,DIN 4/9-13, 1/25000сек,3 рег-ки,тест фильтра,Sturm!",
            "GK7210A Мотоблок бензиновый Sturm! 7 лс, редуктор-алюм, 3-х ручейк.шкив, 24 фр. колеса 4.00-8",
            "HK1071-01-08 Степлер усиленный меб.,скобы 53(6-16мм),гвозди 300(15-16мм), рессорный, Hanskonner",
            "1041-05-08 Насадка для кровельных саморезов, 8x65мм, 5 шт, МАГНИТ.НАКОН. Sturm!",
            "PL5117SVE Газонокосилка бензиновая самоходная Sturm!, 5.5 л.с. 51 см, ЭЛЕКТРО-СТАРТЕР",
            "1073-06-03 Пистолет для монтаж.пены,ПЛАСТМАСС.КОРПУС,ствол,игольч.и шар.клапана,нерж.ст.,Sturm!",
            "HID2175 Дрель электрическая Hanskonner, 700Вт, 0-1700об/мин, патрон 13мм, ПОНИЖАЮЩИЙ РЕДУКТОР"
    })
    void doesNotSkipWhenStopWordIsNotProductType(String text) {
        assertThat(classify(text).status()).isEqualTo(ImportItemStatus.PENDING);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Монтажный уголок, оцинк. 40х40х40х1,8 мм (50 шт.), поштучно",
            "Усиленный уголок, оцинк. 70х70х55 мм (20 шт.), поштучно",
            "Соединительный уголок, оцинк. 90х90х65 мм (20 шт.), поштучно",
            "Монтажная пластина, оцинк. 200х300х1,8 мм (10 шт.), поштучно",
            "Угольные щетки 04-132 аналог Интерскол УШМ-125/1400ЭЛ 6*9*16 мм",
            "СТАЛЬНОЙ ШАРИК 4.8,2160028,MAKITA",
            "ПРОМ Саморез 4,2х51 по металлу полусфера с пресс-шайбой, оцинк., острый",
            "ПРОМ Саморезы по ГВЛ 3,9х45,потай,двухзаходная резьба,оксид"
    })
    void skipsWhenStopWordFollowsModifiers(String text) {
        assertThat(classify(text).status()).isEqualTo(ImportItemStatus.SKIPPED);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Насадка магнитная для саморезов СИЛАЧ 8х48мм, Cr-V, 6-гр гол, 2шт/уп",
            "Набор для уборки InLoran совок и щетка",
            "Дрель-шуруповерт аккум. ХОПЕР ДА -10/12/35-2АК (12В, 35Н*м, 2акк 2А*ч,кейс)",
            "Болторез 450 мм СИЛАЧ (1/10)",
            "Гайковерт ударный аккум, 650Нм, BL, 18V UNI-M, Stavr SWI 18BL-650V",
            "Корщетка-насадка для УШМ Sturm! тип \"чашка\" М14, D100мм",
            "Грунтозацеп для Окучивания Forza (ПАРА) ГМБ.S32 585.120 сплошной обод , 6-гранная сквозная втулка",
            "ШАЙБА 25,3469485,MAKITA"
    })
    void doesNotSkipWhenStopWordIsNotTheProductType(String text) {
        assertThat(classify(text).status()).isEqualTo(ImportItemStatus.PENDING);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "00001957200 СОБАЧКА СТАРТЕРА FS-400-550,BT-121,TS-420 FARMERTEC,PJ12026,FARMERTEC",
            "HAG13125TJE-19 КОРПУС РЕДУКТОРА /HEAD SHELL/ HANSKONNER",
            "315120110919200 UAZ Гофра воздуш.фильтра УАЗ (ОАО УАЗ )",
            "Фланец редуктора (гайка М*10 1,25левая самоконтрящаяся, шайба редуктора, шайба ножа, чашка)",
            "Храповик стартера б/триммера с лёгким стартом 43сс/52сс",
            "Комплект сальников коленвала СИЛАЧ БТ-525",
            "Бензиновый патрубок 43сс/52сс с фильтром для б/триммера"
    })
    void marksSparePartsWhenPartWordPrecedesStopWord(String text) {
        assertThat(classify(text).status()).isEqualTo(ImportItemStatus.SKIPPED_PART);
    }

    @Test
    void skippedFlagCoversBothSkipStatuses() {
        assertThat(classify("IGP 1500012 фильтр воздушный").skipped()).isTrue();
        assertThat(classify("HAG13125TJE-19 КОРПУС РЕДУКТОРА").skipped()).isTrue();
        assertThat(classify("ID2145P Дрель шуруповерт Sturm!").skipped()).isFalse();
    }

    // ---------- Маршрут ----------

    @Test
    void routesSturmBrands() {
        assertThat(classify("DM2016CE Миксер Sturm!").route()).isEqualTo(Route.STURM);
        assertThat(classify("1010-22-FB0600C Слесарный молоток,ЗАЩИТА ОТ РАСКОЛА, 600гр,СОЮЗ").route())
                .isEqualTo(Route.STURM);
    }

    @Test
    void routesHanskonnerBrandAndSkuSeparatelyFromSturm() {
        assertThat(classify("HRH0926AVS Перфоратор SDS Plus Hanskonner").route()).isEqualTo(Route.HANSKONNER);
        assertThat(classify("Дрель электрическая Хансконнер, 700Вт").route()).isEqualTo(Route.HANSKONNER);
        assertThat(classify("HK1045-19-1/2X10 Головка торцевая 1/2").route()).isEqualTo(Route.HANSKONNER);
        assertThat(classify("1040-02-PH2-100C Отвертка крестовая эргономичная рукоятка").route())
                .isEqualTo(Route.STURM);
    }

    @Test
    void ignoresExcelErrorInColumnB() {
        RowCandidate c = classifier.classify(1, "Краскопульт Hanskonner, 750Вт", "#NULL!", false);

        assertThat(c.route()).isEqualTo(Route.HANSKONNER);
        assertThat(c.sourceSku()).isNull();
        assertThat(c.skuCandidate()).isNull();
        assertThat(c.modelCandidates()).isEmpty();
    }

    @Test
    void ignoresStoredExcelErrorModelInColumnB() {
        RowCandidate c = classifier.classify(1, "Краскопульт Hanskonner, 750Вт", "#NULL!", true);

        assertThat(c.sourceSku()).isNull();
        assertThat(c.skuCandidate()).isNull();
        assertThat(c.modelCandidates()).isEmpty();
    }

    @Test
    void routesOtherBrands() {
        assertThat(classify("Верстак универсальный Stavr ST 1000, складной").route()).isEqualTo(Route.STAVR);
        assertThat(classify("Бетонорез электрический КРАТОН ECC-3500-350").route()).isEqualTo(Route.KRATON);
        assertThat(classify("Бур Кратон SDS-plus S2 d10х1000 мм").route()).isEqualTo(Route.KRATON);
        assertThat(classify("Вал с вибронаконечником BRAIT 1.5M").route()).isEqualTo(Route.BRAIT);
        assertThat(classify("Адаптер Bohrer 14-30 мм для коронок биметаллических").route()).isEqualTo(Route.BOHRER);
        assertThat(classify("Станок TEH 500 токарный").route()).isEqualTo(Route.TEH);                    // синтетика
    }

    @Test
    void routesCyrillicTehBrand() {
        assertThat(classify("Гравер ТЕН TG250V").route()).isEqualTo(Route.TEH);
    }

    @Test
    void doesNotTreatBrandsContainingTehAsTeh() {
        assertThat(classify("Генератор инверторный бензиновый ВАРТЕХ ИГ 4500 О, 3,8кВт").route())
                .isEqualTo(Route.OTHER);
        assertThat(classify("Диск отрезной по металлу Сибртех 743247 230x22.2x2 мм").route())
                .isEqualTo(Route.OTHER);
    }

    @Test
    void routesHoztorgrBrands() {
        assertThat(classify("Грунтозацеп для окучивания Forza (ПАРА) ГМБ.S32").route())
                .isEqualTo(Route.HOZTORG);
        assertThat(classify("Бетономешалка СИЛАЧ Б-225Ч (1000 Вт)").route()).isEqualTo(Route.HOZTORG);
        assertThat(classify("Пила цепная GRAMEX GC 4050").route()).isEqualTo(Route.HOZTORG);          // синтетика
        assertThat(classify("Культиватор ПОЛЕСАД К-900").route()).isEqualTo(Route.HOZTORG);           // синтетика
        assertThat(classify("Плиткорез DAMENTO 800 мм").route()).isEqualTo(Route.HOZTORG);             // синтетика
        assertThat(classify("Триммер GRASSMAN GGT-520").route()).isEqualTo(Route.HOZTORG);             // синтетика
        assertThat(classify("Бетономешалка Варяг Б-200Ч").route()).isEqualTo(Route.HOZTORG);
        assertThat(classify("Дальномер лазерный 100 м, с линзой, батарейки в комплекте, "
                + "50 ячеек памяти Варяг ДЛ-100").route()).isEqualTo(Route.HOZTORG);
    }

    @Test
    void unknownBrandIsOther() {
        assertThat(classify("Бетономешалка ХОПЕР Б-225Ч (1000 Вт)").route()).isEqualTo(Route.OTHER);
    }

    // ---------- Артикул и модель ----------

    @Test
    void takesFirstTokenAsSkuAndDropsItFromName() {
        RowCandidate c = classify("1010-02-FR0600 Молоток 600г. Кованый боек, деревянная рукоятка Sturm!");

        assertThat(c.skuCandidate()).isEqualTo("1010-02-FR0600");
        assertThat(c.nameText()).startsWith("Молоток 600г.");
        assertThat(c.modelCandidates()).isEmpty();
    }

    @Test
    void dropsServiceTokenRusAfterSku() {
        RowCandidate c = classify("1041-05-12 rus Насадка для кровельных саморезов, 12x65мм, 5 шт, Sturm!");

        assertThat(c.skuCandidate()).isEqualTo("1041-05-12");
        assertThat(c.nameText()).startsWith("Насадка");
    }

    @Test
    void numberWithUnitIsNotSku() {
        RowCandidate c = classify("600г Молоток слесарный");   // синтетика

        assertThat(c.skuCandidate()).isNull();
        assertThat(c.nameText()).isEqualTo("600г Молоток слесарный");
    }

    @Test
    void wordWithoutDigitsIsNotSku() {
        assertThat(classify("Верстак универсальный Stavr ST 1000").skuCandidate()).isNull();
    }

    @Test
    void extractsModelWhenThereIsNoSku() {
        RowCandidate stavr = classify(
                "Дрель ударная 750Вт, 13мм, Stavr SID 750-13Q, 2 режима, БЗП 13мм, 0-3000об/мин");
        RowCandidate bench = classify("Верстак универсальный Stavr ST 1000, складной, габариты 1000х600х890мм");
        RowCandidate kraton = classify("Бетонорез электрический КРАТОН ECC-3500-350");

        assertThat(stavr.modelCandidates()).containsExactly("SID 750-13Q");
        assertThat(bench.modelCandidates()).containsExactly("ST 1000");
        assertThat(kraton.modelCandidates()).containsExactly("ECC-3500-350");
    }

    @Test
    void shortOrUnitLikeFragmentsAreNotModels() {
        RowCandidate c = classify("Бур Кратон SDS-plus S2 d10х1000 мм");

        assertThat(c.modelCandidates()).doesNotContain("S2");
        assertThat(c.modelCandidates()).noneMatch(m -> m.length() < 4);
    }

    @Test
    void uniqueColumnBBecomesSku() {
        RowCandidate c = classifier.classify(1, "Молоток Sturm!", "1010-02-FR0600", false);

        assertThat(c.skuCandidate()).isEqualTo("1010-02-FR0600");
        assertThat(c.modelCandidates()).isEmpty();
        assertThat(c.nameText()).isEqualTo("Молоток Sturm!");
    }

    @Test
    void brandInColumnBIsRemovedFromSearchSku() {
        RowCandidate c = classifier.classify(1, "HSPTC Пила цепная Sturm!", "HSPTC STURM", false);

        assertThat(c.route()).isEqualTo(Route.STURM);
        assertThat(c.skuCandidate()).isEqualTo("HSPTC");
        assertThat(c.sourceSku()).isEqualTo("HSPTC");
        assertThat(c.nameText()).isEqualTo("Пила цепная Sturm!");
    }

    @Test
    void varyagBrandInColumnBIsRemovedFromSearchSku() {
        RowCandidate c = classifier.classify(1, "Дальномер лазерный Варяг ДЛ-100", "ВАРЯГ ДЛ-100", false);

        assertThat(c.route()).isEqualTo(Route.HOZTORG);
        assertThat(c.skuCandidate()).isEqualTo("ДЛ-100");
        assertThat(c.nameText()).isEqualTo("Дальномер лазерный Варяг ДЛ-100");
    }

    @Test
    void numericModelWithBrandPrefixIsNotReducedToNumber() {
        RowCandidate c = classifier.classify(1, "Станок TEH 500", "TEH 500", false);

        assertThat(c.skuCandidate()).isEqualTo("TEH 500");
    }

    @Test
    void cyrillicTehBrandInColumnBIsRemovedFromSearchSku() {
        RowCandidate c = classifier.classify(1, "Гравер ТЕН TG250V", "ТЕН TG250V", false);

        assertThat(c.route()).isEqualTo(Route.TEH);
        assertThat(c.skuCandidate()).isEqualTo("TG250V");
        assertThat(c.nameText()).isEqualTo("Гравер ТЕН TG250V");
    }

    @Test
    void repeatedColumnBBecomesModelAndKeepsName() {
        RowCandidate c = classifier.classify(1, "Коронка C30TBF 30 мм", "C30TBF", true);

        assertThat(c.skuCandidate()).isNull();
        assertThat(c.modelCandidates()).contains("C30TBF");
        assertThat(c.nameText()).isEqualTo("Коронка C30TBF 30 мм");
    }

    @Test
    void stavrColumnBBecomesModelEvenWhenUnique() {
        RowCandidate c = classifier.classify(3113,
                "Лобзик 90мм, 800Вт, Stavr SJS 90-800L, БЗП патрон, 800-3000об/мин, ход 23мм",
                "SJS 90-800L", false);

        assertThat(c.route()).isEqualTo(Route.STAVR);
        assertThat(c.skuCandidate()).isNull();
        assertThat(c.modelCandidates()).contains("SJS 90-800L");
        assertThat(c.sourceSkuIsModel()).isTrue();
        assertThat(c.nameText()).startsWith("Лобзик");
    }

    @Test
    void numericStavrColumnBStaysSku() {
        RowCandidate c = classifier.classify(1, "Лобзик Stavr SJS 90-800L", "9031200146", false);

        assertThat(c.route()).isEqualTo(Route.STAVR);
        assertThat(c.skuCandidate()).isEqualTo("9031200146");
        assertThat(c.modelCandidates()).isEmpty();
        assertThat(c.sourceSkuIsModel()).isFalse();
    }

    @Test
    void numberOneBrandRoutesToNumberOne() {
        assertThat(classify("Пила Number One NO-777").route()).isEqualTo(Route.NUMBER_ONE);
        assertThat(classify("Триммер Onemoto 52cc").route()).isEqualTo(Route.NUMBER_ONE);
    }

    @Test
    void blankTextIsHandled() {
        RowCandidate c = classify("   ");

        assertThat(c.skuCandidate()).isNull();
        assertThat(c.route()).isEqualTo(Route.OTHER);
        assertThat(c.status()).isEqualTo(ImportItemStatus.PENDING);
    }
}
