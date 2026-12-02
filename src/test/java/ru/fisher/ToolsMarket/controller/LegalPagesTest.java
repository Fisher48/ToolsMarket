package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.service.CurrentUserService;

import java.util.Optional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Правовые страницы должны открываться без авторизации и содержать реквизиты
 * оператора и актуальную версию документа.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ContextConfiguration(initializers = PostgresTestConfig.class)
class LegalPagesTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CurrentUserService currentUserService;

    @Test
    void legalIndexRedirectsToPrivacyPolicy() throws Exception {
        mockMvc.perform(get("/legal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/legal/privacy-policy"));
    }

    @Test
    void privacyPolicyIsPublicAndContainsOperatorDetails() throws Exception {
        assertLegalPage("/legal/privacy-policy", "Политика в отношении обработки персональных данных");
    }

    @Test
    void personalDataConsentIsPublicAndContainsOperatorDetails() throws Exception {
        assertLegalPage("/legal/personal-data-consent", "Согласие на обработку персональных данных");
    }

    @Test
    void authenticatedUserSeesProfileInHeader() throws Exception {
        User currentUser = new User();
        currentUser.setUsername("legal_user");
        when(currentUserService.findCurrentUser(any(UserDetails.class)))
                .thenReturn(Optional.of(currentUser));

        mockMvc.perform(get("/legal/privacy-policy")
                        .with(user("legal_user").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("legal_user")))
                .andExpect(content().string(not(containsString("Войти"))));
    }

    @Test
    void cookiePolicyIsPublicAndContainsActualCookies() throws Exception {
        mockMvc.perform(get("/legal/cookie-policy"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Политика использования файлов Cookie")))
                .andExpect(content().string(containsString("SESSION")))
                .andExpect(content().string(containsString("XSRF-TOKEN")))
                .andExpect(content().string(containsString("_GRECAPTCHA")))
                .andExpect(content().string(containsString("Ветров Денис Олегович")))
                .andExpect(content().string(containsString("481304456102")))
                .andExpect(content().string(containsString("325480000003202")))
                .andExpect(content().string(containsString("+7 (929) 012-18-18")))
                .andExpect(content().string(containsString("tel:+79290121818")))
                .andExpect(content().string(containsString("01.12.2026")))
                .andExpect(content().string(containsString("1.0")));
    }

    private void assertLegalPage(String url, String title) throws Exception {
        mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(title)))
                .andExpect(content().string(containsString("Ветров Денис Олегович")))
                .andExpect(content().string(containsString("481304456102")))
                .andExpect(content().string(containsString("325480000003202")))
                .andExpect(content().string(containsString("+7 (929) 012-18-18")))
                .andExpect(content().string(containsString("tel:+79290121818")))
                .andExpect(content().string(containsString("01.12.2026")))
                .andExpect(content().string(containsString("1.0")));
    }
}
