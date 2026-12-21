package ru.fisher.ToolsMarket.models;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "banner")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Banner {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 255)
    private String eyebrow;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(name = "accent_word", length = 255)
    private String accentWord;

    @Column(columnDefinition = "TEXT")
    private String subtitle;

    @Column(name = "image_url", length = 1024)
    private String imageUrl;

    @Column(name = "cta_text", length = 100)
    private String ctaText;

    @Column(name = "cta_url", length = 1024)
    private String ctaUrl;

    @Column(name = "show_in_home", nullable = false)
    @Builder.Default
    private boolean showInHome = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "page_key", length = 64)
    private BannerPage pageKey;

    @Column(name = "sort_order", nullable = false)
    @Builder.Default
    private Integer sortOrder = 0;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
