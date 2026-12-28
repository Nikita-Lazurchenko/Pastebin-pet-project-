package pet.project.web.model;

import java.util.Arrays;
import java.util.List;

public enum Expiration {
    NEVER("Never"),
    TEN_MINUTES("10 Minutes"),
    ONE_HOUR("1 Hour"),
    DAY("1 Day"),
    WEEK("1 Week / 7 Days"),
    MONTH("1 Month"),
    YEAR("1 Year"),
    TEN_YEAR("10 Years");

    private final String description;

    Expiration(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }

    public static List<String> getDescriptions() {
        return Arrays.stream(values()).map(Expiration::getDescription).toList();
    }
}
