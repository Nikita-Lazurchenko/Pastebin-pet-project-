package pet.project.web.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import pet.project.web.client.AuthApiResult;
import pet.project.web.client.AuthServiceClient;

import java.nio.charset.StandardCharsets;

@Controller
@RequiredArgsConstructor
public class LoginController {
    private final AuthServiceClient authServiceClient;

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/forgot-password")
    public String forgotPasswordPage() {
        return "forgot-password";
    }

    @PostMapping("/forgot-password")
    public String forgotPassword(@RequestParam("identifier") String identifier, Model model) {
        if (StringUtils.hasText(identifier)) {
            authServiceClient.forgotPassword(identifier.trim());
        }
        model.addAttribute("message",
                "Если аккаунт существует, на его email будет отправлена ссылка для сброса пароля");
        return "forgot-password";
    }

    @GetMapping("/reset-password")
    public String resetPasswordPage(@RequestParam(value = "token", required = false) String token, Model model) {
        model.addAttribute("token", token);
        return "reset-password";
    }

    @PostMapping("/reset-password")
    public String resetPassword(@RequestParam("token") String token,
                                @RequestParam("password") String password,
                                @RequestParam("confirmPassword") String confirmPassword,
                                Model model) {
        String error = validatePassword(password, confirmPassword);
        if (error != null) {
            model.addAttribute("token", token);
            model.addAttribute("error", error);
            return "reset-password";
        }
        AuthApiResult result = authServiceClient.resetPassword(token, password);
        if (result.status() == 204) {
            return "redirect:/login?passwordReset=true";
        }
        model.addAttribute("token", token);
        model.addAttribute("error", "Ссылка недействительна или истекла. Запросите новую.");
        return "reset-password";
    }

    private String validatePassword(String password, String confirmPassword) {
        if (!StringUtils.hasText(password) || password.length() < 6) {
            return "Пароль должен содержать минимум 6 символов";
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            return "Пароль слишком длинный (не более 72 байт)";
        }
        if (!password.equals(confirmPassword)) {
            return "Пароли не совпадают";
        }
        return null;
    }
}
