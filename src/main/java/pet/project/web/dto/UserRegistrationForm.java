package pet.project.web.dto;

import lombok.Data;

@Data
public class UserRegistrationForm {
    private String firstname;
    private String lastname;
    private String username;
    private String email;
    private String password;
}
