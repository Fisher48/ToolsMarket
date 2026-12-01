package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import ru.fisher.ToolsMarket.legal.LegalDocuments;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.models.UserConsent;
import ru.fisher.ToolsMarket.repository.UserConsentRepository;

import java.time.Instant;

@Service
@RequiredArgsConstructor
@Slf4j
public class ConsentService {

    private final UserConsentRepository userConsentRepository;

    @Transactional
    public UserConsent recordRegistrationConsent(User user, String ipAddress, String userAgent) {
        UserConsent consent = UserConsent.builder()
                .user(user)
                .purpose(LegalDocuments.CONSENT_PURPOSE_REGISTRATION)
                .documentCode(LegalDocuments.CONSENT_DOCUMENT_CODE)
                .documentVersion(LegalDocuments.DOCUMENT_VERSION)
                .documentDate(LegalDocuments.PUBLICATION_DATE)
                .grantedAt(Instant.now())
                .ipAddress(limit(ipAddress, 64))
                .userAgent(limit(userAgent, 512))
                .build();

        UserConsent saved = userConsentRepository.save(consent);
        log.info("Зафиксировано согласие на обработку персональных данных: userId={}, purpose={}, version={}",
                user.getId(), saved.getPurpose(), saved.getDocumentVersion());
        return saved;
    }

    private String limit(String value, int maxLength) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }
}
