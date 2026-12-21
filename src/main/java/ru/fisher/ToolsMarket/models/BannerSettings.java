package ru.fisher.ToolsMarket.models;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "banner_settings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BannerSettings {

    public static final long SINGLETON_ID = 1L;
    public static final int DEFAULT_INTERVAL_SECONDS = 6;

    @Id
    private Long id;

    @Column(name = "autoplay_enabled", nullable = false)
    @Builder.Default
    private boolean autoplayEnabled = true;

    @Column(name = "interval_seconds", nullable = false)
    @Builder.Default
    private int intervalSeconds = DEFAULT_INTERVAL_SECONDS;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    @Builder.Default
    private BannerTransition transition = BannerTransition.SLIDE;

    @Column(name = "pause_on_hover", nullable = false)
    @Builder.Default
    private boolean pauseOnHover = true;

    public static BannerSettings defaults() {
        return BannerSettings.builder()
                .id(SINGLETON_ID)
                .autoplayEnabled(true)
                .intervalSeconds(DEFAULT_INTERVAL_SECONDS)
                .transition(BannerTransition.SLIDE)
                .pauseOnHover(true)
                .build();
    }
}
