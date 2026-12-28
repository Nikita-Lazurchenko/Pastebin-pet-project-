package pet.project.auth.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import pet.project.auth.api.RegistrationRequest;
import pet.project.auth.domain.Role;
import pet.project.auth.domain.User;
import pet.project.auth.repository.UserRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceTest {
    private UserRepository repository;
    private UserService service;

    @BeforeEach
    void setUp() {
        repository = mock(UserRepository.class);
        service = new UserService(repository, new BCryptPasswordEncoder());
    }

    @Test
    void registersUserWithBcryptPasswordAndUserRole() {
        when(repository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        User user = service.register(new RegistrationRequest("Ivan", "Ivanov", "ivan_01", "ivan@example.com", "secret123"));

        assertEquals(Role.USER, user.getRole());
        assertEquals("ivan_01", user.getUsername());
        org.junit.jupiter.api.Assertions.assertTrue(user.getPassword().startsWith("$2"));
        org.junit.jupiter.api.Assertions.assertNotEquals("secret123", user.getPassword());
        verify(repository).save(any(User.class));
    }

    @Test
    void rejectsDuplicateUsername() {
        when(repository.existsByUsername("ivan_01")).thenReturn(true);
        RegistrationException error = assertThrows(RegistrationException.class,
                () -> service.register(new RegistrationRequest("Ivan", "Ivanov", "ivan_01", "ivan@example.com", "secret123")));
        assertEquals("username", error.getField());
        verify(repository, never()).save(any());
    }
}
