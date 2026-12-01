package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * Регистрация без согласия запрещена, а при согласии сохраняется запись
 * с целью, версией и датой документа.
 */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class RegistrationConsentTest {

    private static final String USERNAME = "consent_test_user";
    private static final String EMAIL = "consent_test@example.com";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanup() {
        jdbc.execute("TRUNCATE TABLE user_consent, users RESTART IDENTITY CASCADE");
    }

    @Test
    void registrationWithoutConsentIsRejected() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .with(csrf())
                        .param("username", USERNAME)
                        .param("email", EMAIL)
                        .param("password", "password123")
                        .param("confirmPassword", "password123")
                        .param("firstName", "Иван")
                        .param("lastName", "Иванов")
                        .param("phone", "+79001234567"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/register"))
                .andExpect(model().attributeHasFieldErrors("userDto", "personalDataConsent"));

        assertEquals(0, countUsers());
        assertEquals(0, countRegistrationConsents());
    }

    @Test
    void registrationWithConsentStoresConsentRecord() throws Exception {
        mockMvc.perform(post("/auth/register")
                        .with(csrf())
                        .param("username", USERNAME)
                        .param("email", EMAIL)
                        .param("password", "password123")
                        .param("confirmPassword", "password123")
                        .param("firstName", "Иван")
                        .param("lastName", "Иванов")
                        .param("phone", "+79001234567")
                        .param("personalDataConsent", "true"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?success"));

        assertEquals(1, countUsers());

        Map<String, Object> consent = jdbc.queryForMap("""
                SELECT uc.purpose,
                       uc.document_code,
                       uc.document_version,
                       uc.document_date,
                       uc.granted_at
                FROM user_consent uc
                JOIN users u ON u.id = uc.user_id
                WHERE u.username = ?
                """, USERNAME);

        assertEquals("REGISTRATION", consent.get("purpose"));
        assertEquals("PERSONAL_DATA_CONSENT", consent.get("document_code"));
        assertEquals("1.0", consent.get("document_version"));
        assertEquals("2026-12-01", consent.get("document_date").toString());
        assertNotNull(consent.get("granted_at"));
    }

    private int countUsers() {
        Integer result = jdbc.queryForObject(
                "SELECT COUNT(*) FROM users WHERE username = ?",
                Integer.class, USERNAME);
        return result != null ? result : 0;
    }

    private int countRegistrationConsents() {
        Integer result = jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_consent WHERE purpose = 'REGISTRATION'",
                Integer.class);
        return result != null ? result : 0;
    }
}
