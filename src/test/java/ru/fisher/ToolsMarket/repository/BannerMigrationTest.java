package ru.fisher.ToolsMarket.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import ru.fisher.ToolsMarket.PostgresTestConfig;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
class BannerMigrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void bannerTablesExist() {
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.banner')", String.class))
                .isEqualTo("banner");
        assertThat(jdbc.queryForObject("SELECT to_regclass('public.banner_settings')", String.class))
                .isEqualTo("banner_settings");
    }

    @Test
    void bannerIndexesArePartialAndCoverQueries() {
        assertThat(indexDef("idx_banner_home"))
                .contains("(sort_order, id)")
                .contains("WHERE")
                .contains("show_in_home");
        assertThat(indexDef("idx_banner_page"))
                .contains("(page_key, sort_order, id)")
                .contains("WHERE")
                .contains("active");
    }

    @Test
    void bannerSettingsHaveExpectedConstraints() {
        List<String> constraints = jdbc.queryForList(
                "SELECT conname FROM pg_constraint WHERE conrelid = 'banner_settings'::regclass",
                String.class);
        assertThat(constraints).contains(
                "ck_banner_settings_interval",
                "ck_banner_settings_transition");
    }

    @Test
    void seedSettingsAndSixBannersArePresent() {
        Map<String, Object> settings = jdbc.queryForMap(
                "SELECT autoplay_enabled, interval_seconds, transition, pause_on_hover "
                        + "FROM banner_settings WHERE id = 1");
        assertThat(settings.get("autoplay_enabled")).isEqualTo(true);
        assertThat(settings.get("interval_seconds")).isEqualTo(6);
        assertThat(settings.get("transition")).isEqualTo("SLIDE");
        assertThat(settings.get("pause_on_hover")).isEqualTo(true);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM banner", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM banner WHERE show_in_home = TRUE AND active = TRUE",
                Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForList(
                "SELECT page_key FROM banner WHERE page_key IS NOT NULL", String.class))
                .containsExactlyInAnyOrder("DELIVERY", "WARRANTY", "HELP", "BUSINESS");

        List<String> imageUrls = jdbc.queryForList("SELECT image_url FROM banner", String.class);
        assertThat(imageUrls).hasSize(6)
                .allMatch(url -> url.startsWith("/img/banners/hero-") && url.endsWith(".webp"));
    }

    private String indexDef(String indexName) {
        return jdbc.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE schemaname = 'public' AND indexname = ?",
                new Object[]{indexName}, String.class);
    }
}
