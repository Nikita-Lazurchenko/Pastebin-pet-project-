package pet.project.web.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PasteView {
    private String hash;
    private String paste;
    private String category;
    private String tag;
    private String expiration;
    private String createdAtRelative;
    private String access;
    private Boolean twoFactorAuthentication;
    private String title;
    private String views;
    private Long userId;
    private String username;
}
