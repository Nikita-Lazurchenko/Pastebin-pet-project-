package pet.project.paste.domain;

import pet.project.shared.domain.DisplayEnum;

public enum TwoFactorAuthentication implements DisplayEnum{
    ON, OFF;

    public Boolean isEnabled() {
        return this == ON;
    }

}
