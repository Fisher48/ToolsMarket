package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import ru.fisher.ToolsMarket.dto.ParsedProductData;
import ru.fisher.ToolsMarket.supplierimport.source.StavrSource;
import ru.fisher.ToolsMarket.supplierimport.source.SupplierProduct;
import ru.fisher.ToolsMarket.util.ProductPageParser;

import java.net.URI;
import java.util.ArrayList;

@Component
@RequiredArgsConstructor
public class StavrParser implements ProductPageParser {

    static final String SITE = "stavr-tools.ru";
    private static final String DESCRIPTION_PLACEHOLDER = "<p>Описание временно недоступно</p>";

    private final StavrSource source;

    @Override
    public boolean supports(String url) {
        String host = hostOf(url);
        return host != null && (host.equals(SITE) || host.endsWith("." + SITE));
    }

    @Override
    public ParsedProductData parse(String url) throws Exception {
        return toParsedData(source.parse(url));
    }

    static ParsedProductData toParsedData(SupplierProduct product) {
        ParsedProductData data = new ParsedProductData();
        data.setName(product.name());
        data.setSku(product.sku());
        data.setPrice(product.price());
        data.setShortDescription(product.name());
        data.setDescription(product.description() == null || product.description().isBlank()
                ? DESCRIPTION_PLACEHOLDER
                : product.description());
        data.setImageUrls(product.imageUrls() == null ? new ArrayList<>() : new ArrayList<>(product.imageUrls()));
        return data;
    }

    private static String hostOf(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? null : host.toLowerCase();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
