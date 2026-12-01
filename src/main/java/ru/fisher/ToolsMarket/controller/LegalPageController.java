package ru.fisher.ToolsMarket.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import ru.fisher.ToolsMarket.legal.LegalDocuments;

import java.time.format.DateTimeFormatter;

/**
 * Публичные правовые страницы. Доступны без авторизации (см. SecurityConfig).
 */
@Controller
@RequestMapping("/legal")
public class LegalPageController {

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy");

    @GetMapping
    public String legalIndex() {
        return "redirect:/legal/privacy-policy";
    }

    @GetMapping("/privacy-policy")
    public String privacyPolicy(Model model) {
        addCommonAttributes(model);
        return "legal/privacy-policy";
    }

    @GetMapping("/personal-data-consent")
    public String personalDataConsent(Model model) {
        addCommonAttributes(model);
        return "legal/personal-data-consent";
    }

    @GetMapping("/cookie-policy")
    public String cookiePolicy(Model model) {
        addCommonAttributes(model);
        return "legal/cookie-policy";
    }

    private void addCommonAttributes(Model model) {
        model.addAttribute("siteUrl", LegalDocuments.SITE_URL);
        model.addAttribute("operatorFullName", LegalDocuments.OPERATOR_FULL_NAME);
        model.addAttribute("operatorShortName", LegalDocuments.OPERATOR_SHORT_NAME);
        model.addAttribute("operatorInn", LegalDocuments.OPERATOR_INN);
        model.addAttribute("operatorOgrnip", LegalDocuments.OPERATOR_OGRNIP);
        model.addAttribute("operatorAddress", LegalDocuments.OPERATOR_ADDRESS);
        model.addAttribute("operatorEmail", LegalDocuments.OPERATOR_EMAIL);
        model.addAttribute("operatorPhone", LegalDocuments.OPERATOR_PHONE);
        model.addAttribute("operatorPhoneHref", LegalDocuments.OPERATOR_PHONE_HREF);
        model.addAttribute("publicationDate", LegalDocuments.PUBLICATION_DATE.format(DATE_FORMATTER));
        model.addAttribute("documentVersion", LegalDocuments.DOCUMENT_VERSION);
    }
}
