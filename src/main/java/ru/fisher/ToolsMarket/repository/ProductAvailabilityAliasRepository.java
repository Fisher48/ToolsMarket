package ru.fisher.ToolsMarket.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import ru.fisher.ToolsMarket.models.ProductAvailabilityAlias;

@Repository
public interface ProductAvailabilityAliasRepository extends JpaRepository<ProductAvailabilityAlias, Long> {
}
