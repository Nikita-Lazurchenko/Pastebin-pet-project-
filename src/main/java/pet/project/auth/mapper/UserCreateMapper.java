package pet.project.auth.mapper;

import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import pet.project.auth.domain.Role;
import pet.project.auth.domain.User;
import pet.project.auth.dto.UserCreateDto;
import pet.project.shared.mapper.Mapper;

@Component
@RequiredArgsConstructor
public class UserCreateMapper implements Mapper<User, UserCreateDto>{
    private final PasswordEncoder passwordEncoder;


    @Override
    public User mapFrom(UserCreateDto userCreateDto) {
        return User.builder()
                .firstname(userCreateDto.getFirstname())
                .lastname(userCreateDto.getLastname())
                .email(userCreateDto.getEmail())
                .username(userCreateDto.getUsername())
                .password(passwordEncoder.encode(userCreateDto.getPassword()))
                .role(userCreateDto.getRole() != null ? Role.valueOf(userCreateDto.getRole().toUpperCase()) : Role.USER)
                .build();
    }
}
