package ru.fisher.ToolsMarket.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import ru.fisher.ToolsMarket.models.UserConsent;

public interface UserConsentRepository extends JpaRepository<UserConsent, Long> {
}
