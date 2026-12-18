package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.models.PasswordResetToken;
import ru.fisher.ToolsMarket.models.User;
import ru.fisher.ToolsMarket.repository.PasswordResetTokenRepository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetService {

    private static final int TOKEN_BYTES = 32;
    static final Duration TOKEN_TTL = Duration.ofMinutes(60);

    private final PasswordResetTokenRepository tokenRepository;
    private final UserService userService;
    private final EmailService emailService;
    private final SessionRegistry sessionRegistry;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${app.base.url}")
    private String baseUrl;

    /**
     * Запрос ссылки на сброс пароля. Ответ всегда нейтрален: не раскрываем,
     * существует ли аккаунт с таким email.
     */
    @Transactional
    public void requestReset(String email, String ipAddress) {
        String normalizedEmail = UserService.normalizeEmail(email);
        if (normalizedEmail == null) {
            return;
        }

        Optional<User> userOpt = userService.findByEmailIgnoreCase(normalizedEmail)
                .filter(User::isEnabled)
                .filter(u -> UserService.normalizeEmail(u.getEmail()) != null);

        if (userOpt.isEmpty()) {
            log.info("Запрос сброса пароля для неизвестного email: {}", maskEmail(normalizedEmail));
            return;
        }

        User user = userOpt.get();
        String rawToken = createToken(user, ipAddress);
        String resetLink = buildResetLink(rawToken);

        boolean sent = emailService.sendPasswordResetEmail(user.getEmail(), user.getUsername(), resetLink);
        if (!sent) {
            tokenRepository.deleteByUserId(user.getId());
            log.warn("Письмо для сброса пароля не отправлено пользователю {}; токен отозван",
                    user.getUsername());
            return;
        }
        log.info("Ссылка сброса пароля создана и отправлена пользователю {}", user.getUsername());
    }

    /**
     * Одноразовая ссылка для администратора (для пользователей без email).
     * Возвращает «сырую» ссылку — в БД хранится только её хеш.
     */
    @Transactional
    public String createResetLink(Long userId) {
        User user = userService.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Пользователь не найден"));

        String rawToken = createToken(user, null);
        log.info("Администратор создал ссылку сброса пароля для пользователя {}", user.getUsername());
        return buildResetLink(rawToken);
    }

    @Transactional(readOnly = true)
    public Optional<User> validateToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }

        return tokenRepository.findByTokenHash(hash(rawToken))
                .filter(token -> token.isUsable(Instant.now()))
                .flatMap(token -> userService.findById(token.getUserId()))
                .filter(User::isEnabled);
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        Instant now = Instant.now();

        PasswordResetToken token = tokenRepository.findByTokenHash(hash(rawToken))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Ссылка недействительна или истекла"));

        if (!token.isUsable(now)) {
            throw new IllegalArgumentException("Ссылка недействительна или истекла");
        }

        User user = userService.findById(token.getUserId())
                .orElseThrow(() -> new IllegalArgumentException(
                        "Ссылка недействительна или истекла"));

        if (!user.isEnabled()) {
            throw new IllegalArgumentException("Ссылка недействительна или истекла");
        }

        userService.resetPassword(user.getId(), newPassword);

        token.setUsedAt(now);
        tokenRepository.save(token);

        expireSessions(user.getUsername());
        log.info("Пароль пользователя {} сброшен по токену", user.getUsername());
    }

    private String createToken(User user, String ipAddress) {
        tokenRepository.deleteByUserId(user.getId());

        byte[] bytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Instant now = Instant.now();

        PasswordResetToken token = PasswordResetToken.builder()
                .userId(user.getId())
                .tokenHash(hash(rawToken))
                .expiresAt(now.plus(TOKEN_TTL))
                .createdAt(now)
                .ipAddress(ipAddress)
                .build();

        tokenRepository.save(token);
        return rawToken;
    }

    private String buildResetLink(String rawToken) {
        String base = baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
        return base + "/auth/reset-password?token=" + rawToken;
    }

    private void expireSessions(String username) {
        for (Object principal : sessionRegistry.getAllPrincipals()) {
            if (principal == null) {
                continue;
            }
            String principalName = principal instanceof UserDetails userDetails
                    ? userDetails.getUsername()
                    : String.valueOf(principal);

            if (username.equals(principalName)) {
                for (SessionInformation session
                        : sessionRegistry.getAllSessions(principal, false)) {
                    session.expireNow();
                }
                log.info("Сессии пользователя {} завершены после сброса пароля", username);
            }
        }
    }

    static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hashed);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 недоступен", e);
        }
    }

    static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return "***";
        }
        String trimmed = email.trim();
        int at = trimmed.lastIndexOf('@');
        String local = at >= 0 ? trimmed.substring(0, at) : trimmed;
        String domain = at >= 0 ? trimmed.substring(at + 1) : null;

        String visible = local.substring(0, Math.min(2, local.length()));
        StringBuilder masked = new StringBuilder(visible).append("***");
        if (domain != null && !domain.isEmpty()) {
            masked.append('@').append(domain);
        }
        return masked.toString();
    }
}
