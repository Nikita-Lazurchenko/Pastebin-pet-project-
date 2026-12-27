package pet.project.auth.exception;

public class UserUpdatePasswordException extends RuntimeException{
    public UserUpdatePasswordException() {
        super("User update password failed");
    }
}