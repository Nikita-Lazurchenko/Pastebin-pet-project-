package pet.project.web.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import pet.project.auth.dto.ChangeUserPasswordDto;
import pet.project.auth.dto.UserCreateDto;
import pet.project.auth.exception.UserUpdatePasswordException;
import pet.project.auth.service.UserService;

import java.nio.charset.StandardCharsets;
import java.security.Principal;

@Controller
@RequiredArgsConstructor
public class LoginController {
    private final UserService userService;

    @GetMapping("/login")
    public String login(Model model){
        model.addAttribute("user", new UserCreateDto());
        return "login";
    }

    @GetMapping("/login/forgot-password")
    public String forgotPasswordPage() {
        return "forgot-password";
    }

    @GetMapping("/login/ott")
    public String ottLoginPage(@RequestParam(value = "sent", required = false) String sent,
                               @RequestParam(value = "error", required = false) String error,
                               @RequestParam(value = "token", required = false) String token,
                               Model model) {
        if (error != null) {
            model.addAttribute("message", "Не удалось отправить письмо. Проверьте настройки почты или попробуйте позже.");
        }
        if (sent != null) {
            model.addAttribute("message", "Если аккаунт с таким username существует, на его email отправлена ссылка для восстановления пароля.");
        }
        if (StringUtils.hasText(token)) {
            model.addAttribute("token", token);
        }
        return "ott-login";
    }

    @GetMapping("/login/change-password")
    public String changePasswordPage(Model model){
        model.addAttribute("user", new ChangeUserPasswordDto());
        return "change-password";
    }

    @PostMapping("/login/change-password")
    public String changePassword(@ModelAttribute("user") ChangeUserPasswordDto changeUserPasswordDto,
                                 BindingResult bindingResult,
                                 Principal principal){
        validateNewPassword(changeUserPasswordDto, bindingResult);
        if (bindingResult.hasErrors()) {
            changeUserPasswordDto.setPassword(null);
            changeUserPasswordDto.setConfirmPassword(null);
            return "change-password";
        }

        changeUserPasswordDto.setUsername(principal.getName());

        String username = changeUserPasswordDto.getUsername();
        String newPassword = changeUserPasswordDto.getPassword();

        try {
            userService.updateUserPassword(username, newPassword);
        } catch (UserUpdatePasswordException e) {
            bindingResult.reject("password.update.failed", "Не удалось обновить пароль. Попробуйте ещё раз.");
            changeUserPasswordDto.setPassword(null);
            changeUserPasswordDto.setConfirmPassword(null);
            return "change-password";
        }

        return "redirect:/login";
    }

    private void validateNewPassword(ChangeUserPasswordDto dto, BindingResult bindingResult) {
        String password = dto.getPassword();
        String confirmation = dto.getConfirmPassword();

        if (!StringUtils.hasText(password)) {
            bindingResult.rejectValue("password", "NotBlank", "Введите новый пароль");
        } else if (password.length() < 6) {
            bindingResult.rejectValue("password", "Size", "Минимум 6 символов");
        } else if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            bindingResult.rejectValue("password", "Size", "Пароль слишком длинный (не более 72 байт)");
        }

        if (!StringUtils.hasText(confirmation)) {
            bindingResult.rejectValue("confirmPassword", "NotBlank", "Подтвердите пароль");
        } else if (password != null && !password.equals(confirmation)) {
            bindingResult.rejectValue("confirmPassword", "PasswordMismatch", "Пароли не совпадают");
        }
    }
}
