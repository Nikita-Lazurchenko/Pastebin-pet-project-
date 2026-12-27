package pet.project.web.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import pet.project.auth.domain.Role;
import pet.project.auth.dto.UserCreateDto;
import pet.project.auth.service.UserService;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

@Controller
@RequiredArgsConstructor
public class RegistrationController {
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{3,50}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final UserService userService;

    @GetMapping("/registration")
    public String fillingRegistrationData(Model model){
        model.addAttribute("user", new UserCreateDto());

        return "registration";
    }

    @PostMapping("/registration")
    public String saveRegistrationData(@ModelAttribute("user") UserCreateDto userCreateDto,
                                       BindingResult bindingResult){
        userCreateDto.setRole(Role.USER.name());
        validate(userCreateDto, bindingResult);

        if (bindingResult.hasErrors()) {
            userCreateDto.setPassword(null);
            return "registration";
        }

        try {
            userService.save(userCreateDto);
        } catch (DataIntegrityViolationException e) {
            bindingResult.reject("registration.duplicate", "Пользователь с таким именем или email уже существует");
            userCreateDto.setPassword(null);
            return "registration";
        }

        return "redirect:/login";
    }

    private void validate(UserCreateDto user, BindingResult bindingResult) {
        validateRequiredText(user.getFirstname(), "firstname", "Введите имя", 50, bindingResult);
        validateRequiredText(user.getLastname(), "lastname", "Введите фамилию", 50, bindingResult);

        if (!StringUtils.hasText(user.getUsername())) {
            bindingResult.rejectValue("username", "NotBlank", "Введите username");
        } else if (!USERNAME_PATTERN.matcher(user.getUsername()).matches()) {
            bindingResult.rejectValue("username", "Pattern", "Username: от 3 до 50 символов, только латиница, цифры и _");
        } else if (userService.usernameExists(user.getUsername())) {
            bindingResult.rejectValue("username", "Duplicate", "Этот username уже занят");
        }

        if (!StringUtils.hasText(user.getEmail())) {
            bindingResult.rejectValue("email", "NotBlank", "Введите email");
        } else if (user.getEmail().length() > 255 || !EMAIL_PATTERN.matcher(user.getEmail()).matches()) {
            bindingResult.rejectValue("email", "Email", "Введите корректный email");
        } else if (userService.emailExists(user.getEmail())) {
            bindingResult.rejectValue("email", "Duplicate", "Этот email уже зарегистрирован");
        }

        String password = user.getPassword();
        if (!StringUtils.hasText(password)) {
            bindingResult.rejectValue("password", "NotBlank", "Введите пароль");
        } else if (password.length() < 6) {
            bindingResult.rejectValue("password", "Size", "Минимум 6 символов");
        } else if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            bindingResult.rejectValue("password", "Size", "Пароль слишком длинный (не более 72 байт)");
        }
    }

    private void validateRequiredText(String value, String field, String blankMessage,
                                      int maxLength, BindingResult bindingResult) {
        if (!StringUtils.hasText(value)) {
            bindingResult.rejectValue(field, "NotBlank", blankMessage);
        } else if (value.length() > maxLength) {
            bindingResult.rejectValue(field, "Size", "Не более " + maxLength + " символов");
        }
    }
}
