package pet.project.paste.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import pet.project.paste.domain.Access;
import pet.project.paste.dto.PasteViewDto;
import pet.project.paste.exception.EmailDeliveryException;
import pet.project.paste.exception.InvalidTwoFactorException;
import pet.project.paste.exception.PrivatePasteAccessException;
import pet.project.paste.exception.TwoFactorRequiredException;

import java.util.Locale;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class PasteAccessService {
    private final PasteService pasteService;
    private final PasteTwoFactorAuthenticationService twoFactorAuthenticationService;

    public PasteViewDto view(String hash, Long viewerId) {
        PasteViewDto paste = pasteService.findByHash(hash);
        Access access = accessOf(paste);
        if (access == Access.UNLISTED) {
            throw new TwoFactorRequiredException(hash);
        }
        if (access == Access.PRIVATE && !Objects.equals(viewerId, paste.getUserId())) {
            throw new PrivatePasteAccessException(hash);
        }
        pasteService.registerView(paste);
        return paste;
    }

    public void sendAccessLink(String hash, String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email is required for the access link");
        }
        PasteViewDto paste = pasteService.findByHash(hash);
        if (accessOf(paste) != Access.UNLISTED) {
            throw new IllegalArgumentException("Access link is only available for unlisted pastes");
        }
        if (!twoFactorAuthenticationService.sendLinkToEmail(hash, email)) {
            throw new EmailDeliveryException("Could not send access link email");
        }
    }

    public PasteViewDto verifyAccess(String hash, String email, String token, Long viewerId) {
        if (email == null || email.isBlank() || token == null || token.isBlank()) {
            throw new InvalidTwoFactorException(hash);
        }
        if (!Boolean.TRUE.equals(twoFactorAuthenticationService
                .checkHashTwoFactorAuthentication(hash, token, email))) {
            throw new InvalidTwoFactorException(hash);
        }
        PasteViewDto paste = pasteService.findByHash(hash);
        Access access = accessOf(paste);
        if (access == Access.PRIVATE && !Objects.equals(viewerId, paste.getUserId())) {
            throw new PrivatePasteAccessException(hash);
        }
        pasteService.registerView(paste);
        return paste;
    }

    private Access accessOf(PasteViewDto paste) {
        try {
            return Access.valueOf(paste.getAccess().trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalStateException("Unknown paste access: " + paste.getAccess(), e);
        }
    }
}
