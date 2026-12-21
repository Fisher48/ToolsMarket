package ru.fisher.ToolsMarket.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.fisher.ToolsMarket.models.BannerSettings;

public interface BannerSettingsRepository extends JpaRepository<BannerSettings, Long> {
}
