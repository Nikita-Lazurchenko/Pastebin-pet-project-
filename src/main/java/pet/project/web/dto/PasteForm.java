package pet.project.web.dto;

import lombok.Data;

@Data
public class PasteForm {
    private String paste;
    private String category;
    private String tag;
    private String expiration;
    private String access;
    private String title;
}
