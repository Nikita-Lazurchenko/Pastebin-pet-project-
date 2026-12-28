package pet.project.auth.api;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pet.project.auth.domain.User;
import pet.project.auth.service.RegistrationException;
import pet.project.auth.service.UserService;

import java.net.URI;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class RegistrationController {
    private final UserService userService;

    public RegistrationController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody RegistrationRequest request) {
        try {
            User user = userService.register(request);
            return ResponseEntity.created(URI.create("/api/users/" + user.getId())).body(UserResponse.from(user));
        } catch (RegistrationException e) {
            return ResponseEntity.badRequest().body(Map.of("field", e.getField(), "message", e.getMessage()));
        }
    }
}
