package ru.fisher.ToolsMarket.legal;

import java.time.LocalDate;

/**
 * Единый источник реквизитов оператора и версий правовых документов.
 * Эти же значения используются при сохранении факта согласия.
 */
public final class LegalDocuments {

    private LegalDocuments() {
    }

    public static final String SITE_URL = "https://18wolt.ru";

    public static final String OPERATOR_FULL_NAME =
            "Индивидуальный предприниматель Ветров Денис Олегович";
    public static final String OPERATOR_SHORT_NAME = "Ветров Денис Олегович";
    public static final String OPERATOR_INN = "481304456102";
    public static final String OPERATOR_OGRNIP = "325480000003202";
    public static final String OPERATOR_ADDRESS =
            "398513, Липецкая обл., Липецкий р-н, с. Частая Дубрава, ул. Острякова, д. 15, кв. 1";
    public static final String OPERATOR_EMAIL = "toolsmarket48@yandex.ru";
    public static final String OPERATOR_PHONE = "+7 (900) 600-94-70";
    public static final String OPERATOR_PHONE_HREF = "+79006009470";

    public static final LocalDate PUBLICATION_DATE = LocalDate.of(2026, 12, 1);
    public static final String DOCUMENT_VERSION = "1.0";

    public static final String CONSENT_PURPOSE_REGISTRATION = "REGISTRATION";
    public static final String CONSENT_DOCUMENT_CODE = "PERSONAL_DATA_CONSENT";
    public static final String PRIVACY_POLICY_CODE = "PRIVACY_POLICY";
    public static final String COOKIE_POLICY_CODE = "COOKIE_POLICY";
}
