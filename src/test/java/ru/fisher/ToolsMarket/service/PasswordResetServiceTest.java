package ru.fisher.ToolsMarket.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ru.fisher.ToolsMarket.PostgresTestConfig;
import ru.fisher.ToolsMarket.models.PasswordResetToken;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.repository.PasswordResetTokenRepository;
import ru.fisher.ToolsMarket.repository.UserRepository;

import java.time.Instant;
import java.util.HashSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SpringBootTest
@ContextConfiguration(initializers = PostgresTestConfig.class)
class PasswordResetServiceTest {

    private static final String RAW_PASSWORD = "oldpassword";

    @Autowired
    private PasswordResetService passwordResetService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private PasswordResetTokenRepository tokenRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private EmailService emailService;

    @BeforeEach
    void setUp() {
        reset(emailService);
        tokenRepository.deleteAll();
    }

    @AfterEach
    void cleanup() {
        jdbc.execute("TRUNCATE TABLE password_reset_tokens, user_consent, users RESTART IDENTITY CASCADE");
    }

    @Test
    void requestResetCreatesSingleUseTokenAndSendsEmail() {
        User user = createUser("reset_user", "reset_user@example.com");
        stubEmailSent();

        passwordResetService.requestReset("reset_user@example.com", "127.0.0.1");

        assertThat(tokenRepository.count()).isEqualTo(1);

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(
                eq("reset_user@example.com"), eq("reset_user"), linkCaptor.capture());

        String token = extractToken(linkCaptor.getValue());
        assertThat(passwordResetService.validateToken(token)).isPresent();

        passwordResetService.resetPassword(token, "newpassword123");

        User updated = userRepository.findById(user.getId()).orElseThrow();
        assertThat(passwordEncoder.matches("newpassword123", updated.getPassword())).isTrue();
        assertThat(passwordResetService.validateToken(token)).isEmpty();
        assertThatThrownBy(() -> passwordResetService.resetPassword(token, "anotherpass1"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requestResetForUnknownEmailDoesNothing() {
        passwordResetService.requestReset("nobody@example.com", "127.0.0.1");

        assertThat(tokenRepository.count()).isZero();
        verifyNoInteractions(emailService);
    }

    @Test
    void requestResetForExistingUserWithoutEmailDoesNothing() {
        createUser("no_email_user", null);

        passwordResetService.requestReset("no_email_user@example.com", "127.0.0.1");

        assertThat(tokenRepository.count()).isZero();
        verifyNoInteractions(emailService);
    }

    @Test
    void requestResetRevokesTokenWhenEmailFails() {
        User user = createUser("fail_user", "fail@example.com");
        when(emailService.sendPasswordResetEmail(
                anyString(), anyString(), anyString())).thenReturn(false);

        passwordResetService.requestReset("fail@example.com", "127.0.0.1");

        assertThat(tokenRepository.count()).isZero();
        verify(emailService).sendPasswordResetEmail(
                eq("fail@example.com"), eq(user.getUsername()), anyString());
    }

    @Test
    void requestResetIsCaseInsensitive() {
        User user = createUser("mixed_user", "Mixed@Case.COM");
        stubEmailSent();

        passwordResetService.requestReset("mixed@case.com", "127.0.0.1");

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(
                eq("Mixed@Case.COM"), eq("mixed_user"), linkCaptor.capture());
        assertThat(passwordResetService.validateToken(extractToken(linkCaptor.getValue())))
                .map(User::getId)
                .contains(user.getId());
    }

    @Test
    void requestResetRevokesPreviousToken() {
        createUser("repeat_user", "repeat@example.com");
        stubEmailSent();

        passwordResetService.requestReset("repeat@example.com", "127.0.0.1");
        passwordResetService.requestReset("repeat@example.com", "127.0.0.1");

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService, times(2)).sendPasswordResetEmail(
                eq("repeat@example.com"), eq("repeat_user"), linkCaptor.capture());

        String firstToken = extractToken(linkCaptor.getAllValues().get(0));
        String secondToken = extractToken(linkCaptor.getAllValues().get(1));

        assertThat(tokenRepository.count()).isEqualTo(1);
        assertThat(passwordResetService.validateToken(firstToken)).isEmpty();
        assertThat(passwordResetService.validateToken(secondToken)).isPresent();
    }

    @Test
    void expiredTokenIsRejected() {
        User user = createUser("expired_user", "expired@example.com");

        PasswordResetToken token = PasswordResetToken.builder()
                .userId(user.getId())
                .tokenHash(PasswordResetService.hash("expired-token"))
                .expiresAt(Instant.now().minusSeconds(60))
                .createdAt(Instant.now().minusSeconds(120))
                .build();
        tokenRepository.save(token);

        assertThat(passwordResetService.validateToken("expired-token")).isEmpty();
        assertThatThrownBy(() ->
                passwordResetService.resetPassword("expired-token", "newpassword123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("недействительна");
    }

    @Test
    void resetRejectsPasswordEqualToCurrent() {
        createUser("same_user", "same@example.com");
        stubEmailSent();

        passwordResetService.requestReset("same@example.com", "127.0.0.1");

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(
                eq("same@example.com"), eq("same_user"), linkCaptor.capture());
        String token = extractToken(linkCaptor.getValue());

        assertThatThrownBy(() ->
                passwordResetService.resetPassword(token, RAW_PASSWORD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("отличаться");
    }

    @Test
    void createResetLinkWorksForUserWithoutEmail() {
        User user = createUser("no_email_user", null);

        String link = passwordResetService.createResetLink(user.getId());

        assertThat(link).contains("/auth/reset-password?token=");
        String token = extractToken(link);
        assertThat(passwordResetService.validateToken(token))
                .map(User::getId)
                .contains(user.getId());
        verifyNoInteractions(emailService);
    }

    @Test
    void normalizeEmailTrimsAndLowercases() {
        assertThat(UserService.normalizeEmail("  User@Example.COM "))
                .isEqualTo("user@example.com");
        assertThat(UserService.normalizeEmail("   ")).isNull();
        assertThat(UserService.normalizeEmail(null)).isNull();
    }

    @Test
    void maskEmailHidesLocalPart() {
        assertThat(PasswordResetService.maskEmail("rybakov48@yandex.ru"))
                .isEqualTo("ry***@yandex.ru");
        assertThat(PasswordResetService.maskEmail("a@b.ru"))
                .isEqualTo("a***@b.ru");
        assertThat(PasswordResetService.maskEmail("no-at-sign"))
                .isEqualTo("no***");
        assertThat(PasswordResetService.maskEmail("@example.com"))
                .isEqualTo("***@example.com");
        assertThat(PasswordResetService.maskEmail("   "))
                .isEqualTo("***");
        assertThat(PasswordResetService.maskEmail(null))
                .isEqualTo("***");
    }

    private void stubEmailSent() {
        when(emailService.sendPasswordResetEmail(anyString(), anyString(), anyString()))
                .thenReturn(true);
    }

    private User createUser(String username, String email) {
        User user = User.builder()
                .username(username)
                .email(email)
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
