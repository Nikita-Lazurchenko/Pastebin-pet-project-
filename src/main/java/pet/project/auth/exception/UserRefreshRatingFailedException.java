package pet.project.auth.exception;

public class UserRefreshRatingFailedException extends RuntimeException {
    public UserRefreshRatingFailedException() {
        super("User refresh rating failed");
    }
}
