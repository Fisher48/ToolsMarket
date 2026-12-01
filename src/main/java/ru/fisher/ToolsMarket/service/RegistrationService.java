package ru.fisher.ToolsMarket.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.fisher.ToolsMarket.models.User;

/**
 * Регистрация пользователя и фиксация согласия выполняются в одной транзакции:
 * пользователь без сохранённого согласия создан быть не должен.
 */
@Service
@RequiredArgsConstructor
public class RegistrationService {

    private final UserService userService;
    private final ConsentService consentService;

    @Transactional
    public User registerUser(String username,
                             String email,
                             String password,
                             String firstName,
                             String lastName,
                             String phone,
                             String ipAddress,
                             String userAgent) {
        User user = userService.registerUser(
                username, email, password, firstName, lastName, phone);
        consentService.recordRegistrationConsent(user, ipAddress, userAgent);
        return user;
    }
}
