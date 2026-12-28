package pet.project.auth.service;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pet.project.auth.api.RegistrationRequest;
import pet.project.auth.domain.Role;
import pet.project.auth.domain.User;
import pet.project.auth.repository.UserRepository;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

@Service
public class UserService implements UserDetailsService {
    private static final Pattern USERNAME = Pattern.compile("^[a-zA-Z0-9_]{3,50}$");
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public User register(RegistrationRequest request) {
        validate(request);
        User user = new User(
                request.firstname().trim(),
                request.lastname().trim(),
                request.username().trim(),
                request.email().trim(),
                passwordEncoder.encode(request.password()),
                Role.USER
        );
        return userRepository.save(user);
    }

    @Override
    @Transactional(readOnly = true)
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        return org.springframework.security.core.userdetails.User
                .withUsername(user.getUsername())
                .password(user.getPassword())
                .roles(user.getRole().name())
                .build();
    }

    private void validate(RegistrationRequest request) {
        if (request == null) {
            throw new RegistrationException("request", "Тело запроса обязательно");
        }
        requireText(request.firstname(), "firstname", 50, "Введите имя");
        requireText(request.lastname(), "lastname", 50, "Введите фамилию");
        if (request.username() == null || !USERNAME.matcher(request.username().trim()).matches()) {
            throw new RegistrationException("username", "Username: от 3 до 50 символов, латиница, цифры и _");
        }
        if (request.email() == null || request.email().trim().length() > 255
                || !EMAIL.matcher(request.email().trim()).matches()) {
            throw new RegistrationException("email", "Введите корректный email");
        }
        String password = request.password();
        if (password == null || password.length() < 6) {
            throw new RegistrationException("password", "Минимум 6 символов");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new RegistrationException("password", "Пароль слишком длинный");
        }
        if (userRepository.existsByUsername(request.username().trim())) {
            throw new RegistrationException("username", "Этот username уже занят");
        }
        if (userRepository.existsByEmail(request.email().trim())) {
            throw new RegistrationException("email", "Этот email уже зарегистрирован");
        }
    }

    private void requireText(String value, String field, int max, String message) {
        if (value == null || value.isBlank()) {
            throw new RegistrationException(field, message);
        }
        if (value.trim().length() > max) {
            throw new RegistrationException(field, "Не более " + max + " символов");
        }
    }
}
