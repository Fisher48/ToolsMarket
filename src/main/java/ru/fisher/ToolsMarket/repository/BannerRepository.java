package ru.fisher.ToolsMarket.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.fisher.ToolsMarket.models.Banner;
import ru.fisher.ToolsMarket.models.BannerPage;

import java.util.List;
import java.util.Optional;

public interface BannerRepository extends JpaRepository<Banner, Long> {

    List<Banner> findByShowInHomeTrueAndActiveTrueOrderBySortOrderAscIdAsc();

    Optional<Banner> findFirstByPageKeyAndActiveTrueOrderBySortOrderAscIdAsc(BannerPage pageKey);

    List<Banner> findAllByOrderBySortOrderAscIdAsc();
}
