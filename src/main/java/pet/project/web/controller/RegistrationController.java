package pet.project.web.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import pet.project.auth.dto.UserCreateDto;
import pet.project.web.client.AuthApiResult;
import pet.project.web.client.AuthServiceClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;

@Controller
@RequiredArgsConstructor
public class RegistrationController {
    private final AuthServiceClient authServiceClient;
    private final ObjectMapper objectMapper;

    @GetMapping("/registration")
    public String fillingRegistrationData(Model model) {
        model.addAttribute("user", new UserCreateDto());
        return "registration";
    }

    @PostMapping("/registration")
    public String saveRegistrationData(@ModelAttribute("user") UserCreateDto user,
                                       BindingResult bindingResult) {
        validateBasic(user, bindingResult);
        if (bindingResult.hasErrors()) {
            user.setPassword(null);
            return "registration";
        }
        AuthApiResult result = authServiceClient.register(user);
        if (result.status() == 201) {
            return "redirect:/login?registered=true";
        }
        if (result.status() == 400) {
            try {
                JsonNode error = objectMapper.readTree(result.body());
                String field = error.path("field").asText("username");
                String message = error.path("message").asText("Ошибка регистрации");
                if (field.equals("firstname") || field.equals("lastname") || field.equals("username")
                        || field.equals("email") || field.equals("password")) {
                    bindingResult.rejectValue(field, "remote", message);
                } else {
                    bindingResult.reject("registration.failed", message);
                }
            } catch (RuntimeException ignored) {
                bindingResult.reject("registration.failed", "Ошибка регистрации");
            }
            user.setPassword(null);
            return "registration";
        }
        bindingResult.reject("registration.unavailable", "Сервис регистрации временно недоступен");
        user.setPassword(null);
        return "registration";
    }

    private void validateBasic(UserCreateDto user, BindingResult bindingResult) {
        if (!StringUtils.hasText(user.getFirstname()) || user.getFirstname().length() > 50) {
            bindingResult.rejectValue("firstname", "Invalid", "Введите имя (до 50 символов)");
        }
        if (!StringUtils.hasText(user.getLastname()) || user.getLastname().length() > 50) {
            bindingResult.rejectValue("lastname", "Invalid", "Введите фамилию (до 50 символов)");
        }
        if (!StringUtils.hasText(user.getUsername())) {
            bindingResult.rejectValue("username", "NotBlank", "Введите username");
        }
        if (!StringUtils.hasText(user.getEmail())) {
            bindingResult.rejectValue("email", "NotBlank", "Введите email");
        }
        if (!StringUtils.hasText(user.getPassword()) || user.getPassword().length() < 6) {
            bindingResult.rejectValue("password", "Size", "Минимум 6 символов");
        } else if (user.getPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            bindingResult.rejectValue("password", "Size", "Пароль слишком длинный");
        }
    }
}
