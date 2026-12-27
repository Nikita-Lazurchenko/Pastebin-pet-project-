package pet.project.auth.dto;

import lombok.Data;

@Data
public class UserCreateDto {
    private String firstname;
    private String lastname;
    private String username;
    private String email;
    private String password;
    private String role;
}