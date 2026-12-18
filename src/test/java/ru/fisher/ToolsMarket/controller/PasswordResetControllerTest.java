package ru.fisher.ToolsMarket.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.repository.PasswordResetTokenRepository;
import ru.fisher.ToolsMarket.repository.UserRepository;
import ru.fisher.ToolsMarket.recaptcha.RecaptchaValidationFilter;
import ru.fisher.ToolsMarket.service.EmailService;
import ru.fisher.ToolsMarket.service.PasswordResetService;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@ContextConfiguration(initializers = PostgresTestConfig.class)
class PasswordResetControllerTest {

    private static final String EMAIL = "controller_reset@example.com";
    private static final String USERNAME = "controller_reset_user";
    private static final String RAW_PASSWORD = "oldpassword";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordResetTokenRepository tokenRepository;
    @Autowired
    private PasswordResetService passwordResetService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private EmailService emailService;

    @AfterEach
    void cleanup() {
        jdbc.execute("TRUNCATE TABLE password_reset_tokens, user_consent, users RESTART IDENTITY CASCADE");
    }

    @Test
    void forgotPasswordPageRenders() throws Exception {
        mockMvc.perform(get("/auth/forgot-password").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/forgot-password"))
                .andExpect(model().attributeExists("forgotPasswordDto"));
    }

    @Test
    void forgotPasswordShowsNeutralMessageAndCreatesToken() throws Exception {
        createUser();
        when(emailService.sendPasswordResetEmail(anyString(), anyString(), anyString()))
                .thenReturn(true);

        mockMvc.perform(post("/auth/forgot-password")
                        .with(csrf())
                        .param("email", EMAIL))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/forgot-password?sent"));

        assertThat(tokenRepository.count()).isEqualTo(1);
    }

    @Test
    void forgotPasswordHidesEmailFailureAndRevokesToken() throws Exception {
        createUser();
        when(emailService.sendPasswordResetEmail(anyString(), anyString(), anyString()))
                .thenReturn(false);

        mockMvc.perform(post("/auth/forgot-password")
                        .with(csrf())
                        .param("email", EMAIL))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/forgot-password?sent"));

        assertThat(tokenRepository.count()).isZero();
    }

    @Test
    void forgotPasswordUnknownEmailUsesSameResponse() throws Exception {
        mockMvc.perform(post("/auth/forgot-password")
                        .with(csrf())
                        .param("email", "nobody@example.com"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/forgot-password?sent"));

        assertThat(tokenRepository.count()).isZero();
    }

    @Test
    void forgotPasswordInvalidEmailRendersForm() throws Exception {
        mockMvc.perform(post("/auth/forgot-password")
                        .with(csrf())
                        .param("email", "not-an-email"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/forgot-password"))
                .andExpect(model().attributeHasFieldErrors("forgotPasswordDto", "email"));
    }

    @Test
    void sentPageShowsNeutralMessage() throws Exception {
        mockMvc.perform(get("/auth/forgot-password").param("sent", "").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("sentMessage"));
    }

    @Test
    void resetPasswordPageWithValidTokenRenders() throws Exception {
        User user = createUser();
        String token = extractToken(passwordResetService.createResetLink(user.getId()));

        mockMvc.perform(get("/auth/reset-password").param("token", token).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/reset-password"))
                .andExpect(model().attributeExists("resetPasswordDto"));
    }

    @Test
    void resetPasswordPageWithInvalidTokenShowsError() throws Exception {
        mockMvc.perform(get("/auth/reset-password").param("token", "invalid").with(csrf()))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/reset-password"))
                .andExpect(model().attribute("tokenInvalid", true));
    }

    @Test
    void resetPasswordChangesPassword() throws Exception {
        User user = createUser();
        String token = extractToken(passwordResetService.createResetLink(user.getId()));

        mockMvc.perform(post("/auth/reset-password")
                        .with(csrf())
                        .param("token", token)
                        .param("password", "newpassword123")
                        .param("confirmPassword", "newpassword123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?reset"));

        User updated = userRepository.findById(user.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("newpassword123", updated.getPassword())).isTrue();
        assertThat(passwordResetService.validateToken(token)).isEmpty();
    }

    @Test
    void resetPasswordMismatchRendersError() throws Exception {
        User user = createUser();
        String token = extractToken(passwordResetService.createResetLink(user.getId()));

        mockMvc.perform(post("/auth/reset-password")
                        .with(csrf())
                        .param("token", token)
                        .param("password", "newpassword123")
                        .param("confirmPassword", "different123"))
                .andExpect(status().isOk())
                .andExpect(view().name("auth/reset-password"))
                .andExpect(model().attributeHasFieldErrors("resetPasswordDto", "passwordsMatch"));
    }

    @Test
    void forgotPasswordTemplateLoadsRecaptchaOnce() throws Exception {
        String template = readTemplate("templates/auth/forgot-password.html");

        assertThat(template).contains("th:src=\"${recaptchaScriptUrl}\"");
        assertThat(template).doesNotContain("https://www.google.com/recaptcha/api.js");
        assertThat(countOccurrences(template, "recaptchaScriptUrl")).isEqualTo(2);
        assertThat(RecaptchaValidationFilter.PASSWORD_RESET_ACTION).matches("[A-Za-z/_]+");
        assertThat(template).contains("action: '" + RecaptchaValidationFilter.PASSWORD_RESET_ACTION + "'");
        assertThat(template).contains("typeof grecaptcha === 'undefined'");
    }

    @Test
    void loginTemplateLoadsRecaptchaOnce() throws Exception {
        String template = readTemplate("templates/auth/login.html");

        assertThat(template).contains("th:src=\"${recaptchaScriptUrl}\"");
        assertThat(template).doesNotContain("https://www.google.com/recaptcha/api.js");
        assertThat(countOccurrences(template, "recaptchaScriptUrl")).isEqualTo(2);
        assertThat(template).contains("action: 'login'");
        assertThat(template).contains("typeof grecaptcha === 'undefined'");
    }

    private static String readTemplate(String path) throws Exception {
        try (var stream = new ClassPathResource(path).getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private User createUser() {
        User user = User.builder()
                .username(USERNAME)
                .email(EMAIL)
                .password(passwordEncoder.encode(RAW_PASSWORD))
                .enabled(true)
                .roles(new HashSet<>())
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();
        return userRepository.saveAndFlush(user);
    }

    private static String extractToken(String link) {
        int index = link.indexOf("token=");
        return link.substring(index + "token=".length());
    }
}
