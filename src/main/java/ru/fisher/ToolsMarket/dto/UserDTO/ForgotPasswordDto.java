package ru.fisher.ToolsMarket.dto.UserDTO;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class ForgotPasswordDto {

    @NotBlank(message = "Email обязателен")
    @Email(message = "Некорректный email адрес")
    private String email;
}
