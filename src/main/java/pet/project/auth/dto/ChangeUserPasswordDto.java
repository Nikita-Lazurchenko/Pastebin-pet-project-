package pet.project.auth.dto;

import lombok.Data;

@Data
public class ChangeUserPasswordDto {
    private String username;
    private String password;
    private String confirmPassword;
}
