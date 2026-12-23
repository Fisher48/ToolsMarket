package ru.fisher.ToolsMarket.supplierimport.source;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import ru.fisher.ToolsMarket.supplierimport.model.Route;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class SupplierNameResolverTest {

    private SupplierNameResolver resolver;

    @BeforeEach
    void setUp() {
        resolver = new SupplierNameResolver(HanskonnerCatalogTest.fixtureCatalog());
    }

    @Test
    void resolvesHanskonnerExamplesByExactTitle() throws IOException {
        assertThat(sku(Route.HANSKONNER, "Краскопульт Hanskonner, 750Вт, 0-1200мл/мин, 100DIN/сек, МАЛОШУМНЫЙ, шнур 4м"))
                .isEqualTo("HSG9675");
        assertThat(sku(Route.HANSKONNER, "Сварочный полуавтомат MIG//MMA/Lift TIG 140 А, Hanskonner"))
                .isEqualTo("HWM240T");
        assertThat(sku(Route.HANSKONNER, "УШМ Hanskonner, 125мм, 1100Вт, 11000 об/мин, суперфланец, быстрозаж.кожух"))
                .isEqualTo("HAG1011");
    }

    @Test
    void resolvesSturmAndEnergomashExamplesByFeed() throws IOException {
        assertThat(sku(Route.STURM, "Щиток защитный лицевой экран прозр. полистирол ПРОМО Sturm!"))
                .isEqualTo("FSP-12-3 rus");
        assertThat(sku(Route.STURM, "Кувалда 1000г которая никогда НЕ ТЕРЯЕТ ГОЛОВУ (ОБРАТ.КЛИН,обрез.фибер.рук),Sturm!"))
                .isEqualTo("1011-02-1000");
        assertThat(sku(Route.STURM, "Шлифлента, 76x533мм, Р40, 10 шт, УВЕЛИЧЕННЫЙ РЕСУРС, Sturm!"))
                .isEqualTo("9010-B76X533-040");
        assertThat(sku(Route.STURM, "Перфоратор Энергомаш, 1000Вт, 26мм, 2Дж, 0-1000об/мин, SDS+, кейс"))
                .isEqualTo("ЭНЕРГО-1000");
    }

    @Test
    void brandFilterKeepsPlacesSeparate() throws IOException {
        SupplierNameResolver.Resolution sturm = resolver.resolve(Route.STURM,
                "Краскопульт Hanskonner, 750Вт, 0-1200мл/мин, 100DIN/сек, МАЛОШУМНЫЙ, шнур 4м");
        SupplierNameResolver.Resolution hans = resolver.resolve(Route.HANSKONNER,
                "Кувалда 1000г которая никогда НЕ ТЕРЯЕТ ГОЛОВУ (ОБРАТ.КЛИН,обрез.фибер.рук),Sturm!");

        assertThat(sturm.unique()).isFalse();
        assertThat(sturm.ambiguous()).isFalse();
        assertThat(hans.unique()).isFalse();
        assertThat(hans.ambiguous()).isFalse();
    }

    @Test
    void identicalAliasesMakeResolutionAmbiguous() throws IOException {
        SupplierNameResolver.Resolution resolution = resolver.resolve(Route.HANSKONNER,
                "УШМ Hanskonner, 125мм, 1100Вт, 4000-10000об/мин, конст эл-ка, черт, mod T");

        assertThat(resolution.unique()).isFalse();
        assertThat(resolution.ambiguous()).isTrue();
        assertThat(resolution.candidates()).containsExactlyInAnyOrder("HAG90125E", "HAG9012TE");
    }

    @Test
    void normalizesPunctuationSpacingAndCase() throws IOException {
        assertThat(sku(Route.HANSKONNER,
                "  краскопульт hanskonner 750вт 0 1200мл/мин 100DIN/сек малошумный шнур 4м "))
                .isEqualTo("HSG9675");
        assertThat(sku(Route.STURM,
                "ШЛИФЛЕНТА 76x533 мм Р40 10 шт УВЕЛИЧЕННЫЙ РЕСУРС STURM"))
                .isEqualTo("9010-B76X533-040");
    }

    @Test
    void numericMismatchIsNotMatched() throws IOException {
        SupplierNameResolver.Resolution resolution = resolver.resolve(Route.HANSKONNER,
                "УШМ Hanskonner, 125мм, 1100Вт, 13000 об/мин, суперфланец, быстрозаж.кожух");

        assertThat(resolution.unique()).isFalse();
    }

    private String sku(Route route, String name) throws IOException {
        SupplierNameResolver.Resolution resolution = resolver.resolve(route, name);
        assertThat(resolution.unique()).as("однозначное совпадение для: " + name).isTrue();
        return resolution.sku();
    }
}
