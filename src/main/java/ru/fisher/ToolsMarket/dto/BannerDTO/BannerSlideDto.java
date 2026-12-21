package ru.fisher.ToolsMarket.dto.BannerDTO;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BannerSlideDto {
    private Long id;
    private String eyebrow;
    private String titlePrefix;
    private String titleAccent;
    private String titleSuffix;
    private String subtitle;
    private String imageUrl;
    private String ctaText;
    private String ctaUrl;
    private String altText;
}
