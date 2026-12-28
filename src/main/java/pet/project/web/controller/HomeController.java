package pet.project.web.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;
import pet.project.shared.domain.DisplayEnum;
import pet.project.web.client.PasteCreateResult;
import pet.project.web.client.PasteFetchResult;
import pet.project.web.client.PasteServiceClient;
import pet.project.web.dto.PasteForm;
import pet.project.web.dto.PasteView;
import pet.project.web.model.Access;
import pet.project.web.model.Category;
import pet.project.web.model.Expiration;
import pet.project.web.security.CurrentUserService;

import java.security.Principal;
import java.util.List;
import java.util.Locale;

@Controller
@RequiredArgsConstructor
public class HomeController {
    private static final int PAGE_NUMBER = 0;
    private static final int PAGE_SIZE = 5;
    private static final int MAX_PASTE_LENGTH = 1_000_000;
    private static final int MAX_TITLE_LENGTH = 128;
    private static final int MAX_TAG_LENGTH = 50;
    private static final int MAX_TAGS = 20;

    private final CurrentUserService currentUserService;
    private final PasteServiceClient pasteServiceClient;

    @GetMapping("/")
    public String home(Model model, Principal principal) {
        OidcUser user = currentUser(principal);
        model.addAttribute("pasteCreation", new PasteForm());
        addReferenceData(model);
        addPasteLists(model, currentUserService.id(user));
        return "home";
    }

    @PostMapping("/")
    public String savePaste(@ModelAttribute("pasteCreation") PasteForm pasteForm,
                            BindingResult bindingResult,
                            Model model,
                            Principal principal) {
        OidcUser user = currentUser(principal);
        validatePaste(pasteForm, bindingResult);

        if (bindingResult.hasErrors()) {
            addReferenceData(model);
            addPasteLists(model, currentUserService.id(user));
            return "home";
        }

        PasteCreateResult result = pasteServiceClient.createPaste(
                pasteForm, currentUserService.id(user), currentUserService.username(user));
        if (!result.success()) {
            bindingResult.reject("pasteService", "Не удалось сохранить пасту. Попробуйте позже.");
            addReferenceData(model);
            addPasteLists(model, currentUserService.id(user));
            return "home";
        }
        return "redirect:/" + result.hash();
    }

    @GetMapping("/{hash}")
    public String showPaste(@PathVariable("hash") String hash,
                            Principal principal,
                            Model model) {
        OidcUser user = currentUser(principal);
        PasteFetchResult result = pasteServiceClient.findPaste(hash, currentUserService.id(user));

        return switch (result.outcome()) {
            case SUCCESS -> {
                addPasteToModel(model, user, result.paste());
                yield "show-paste";
            }
            case PRIVATE_PASTE -> "redirect:/" + hash + "/private-paste";
            case TWO_FACTOR_REQUIRED -> sendAccessLinkAndRedirect(hash, user);
            case NOT_FOUND -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Paste not found");
            case INVALID_TWO_FACTOR, SERVICE_UNAVAILABLE ->
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Paste service is unavailable");
        };
    }

    @GetMapping("/{hash}/two-factor-sent")
    public String twoFactorSent(@PathVariable("hash") String hash,
                                @RequestParam(value = "error", required = false) String error,
                                Model model) {
        if (error != null) {
            model.addAttribute("error", "Не удалось отправить письмо с подтверждением. Проверьте настройки почты или попробуйте позже.");
        }
        return "two-factor-sent";
    }

    @GetMapping("/{hash}/private-paste")
    public String privatePasteMessage(@PathVariable String hash) {
        return "private-paste-message";
    }

    @GetMapping("/{hash}/2fa/{two_factor_hash}")
    public String showPaste(@PathVariable("hash") String hash,
                            @PathVariable("two_factor_hash") String twoFactorHash,
                            Principal principal,
                            Model model) {
        OidcUser user = currentUser(principal);
        PasteFetchResult result = pasteServiceClient.verifyTwoFactor(
                hash, twoFactorHash, currentUserService.email(user), currentUserService.id(user));

        return switch (result.outcome()) {
            case SUCCESS -> {
                addPasteToModel(model, user, result.paste());
                yield "show-paste";
            }
            case INVALID_TWO_FACTOR -> "redirect:/" + hash + "/2fa/wrong-two-factor-hash";
            case PRIVATE_PASTE -> "redirect:/" + hash + "/private-paste";
            case NOT_FOUND -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Paste not found");
            case TWO_FACTOR_REQUIRED, SERVICE_UNAVAILABLE ->
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Paste service is unavailable");
        };
    }

    @GetMapping("/{hash}/2fa/wrong-two-factor-hash")
    public String wrongTwoFactorHash(@PathVariable String hash) {
        return "wrong-two-factor-hash";
    }

    @GetMapping("/favicon.ico")
    @ResponseBody
    public void returnNoFavicon() {
        // Метод ничего не возвращает и просто гасит запрос браузера.
    }

    private String sendAccessLinkAndRedirect(String hash, OidcUser user) {
        boolean sent = pasteServiceClient.sendAccessLink(hash, currentUserService.email(user));
        return sent
                ? "redirect:/" + hash + "/two-factor-sent"
                : "redirect:/" + hash + "/two-factor-sent?error=true";
    }

    private OidcUser currentUser(Principal principal) {
        return (OidcUser) ((Authentication) principal).getPrincipal();
    }

    private void addReferenceData(Model model) {
        model.addAttribute("category", DisplayEnum.getDisplayNames(Category.class));
        model.addAttribute("expiration", Expiration.getDescriptions());
        model.addAttribute("access", DisplayEnum.getDisplayNames(Access.class));
    }

    private void addPasteToModel(Model model, OidcUser user, PasteView pasteView) {
        model.addAttribute("title", pasteView.getTitle());
        model.addAttribute("views", pasteView.getViews());
        model.addAttribute("createdAtRelative", pasteView.getCreatedAtRelative());
        model.addAttribute("text", pasteView.getPaste());
        model.addAttribute("category", pasteView.getCategory());
        model.addAttribute("tags", pasteView.getTag());
        model.addAttribute("expiration", pasteView.getExpiration());
        addPasteLists(model, currentUserService.id(user));
    }

    private void addPasteLists(Model model, Long userId) {
        List<PasteView> authorPasteList = pasteServiceClient.getAuthorPastes(userId, PAGE_NUMBER, PAGE_SIZE);
        model.addAttribute("PublicAuthorPastes", authorPasteList);

        List<PasteView> publicPasteList = pasteServiceClient.getPublicPastes(PAGE_NUMBER, PAGE_SIZE);
        model.addAttribute("PublicPastes", publicPasteList);
    }

    private void validatePaste(PasteForm dto, BindingResult bindingResult) {
        if (!StringUtils.hasText(dto.getPaste())) {
            bindingResult.rejectValue("paste", "NotBlank", "Введите текст пасты");
        } else if (dto.getPaste().length() > MAX_PASTE_LENGTH) {
            bindingResult.rejectValue("paste", "Size", "Текст пасты не должен превышать " + MAX_PASTE_LENGTH + " символов");
        }

        if (!StringUtils.hasText(dto.getTitle())) {
            bindingResult.rejectValue("title", "NotBlank", "Введите заголовок");
        } else if (dto.getTitle().length() > MAX_TITLE_LENGTH) {
            bindingResult.rejectValue("title", "Size", "Заголовок не должен превышать " + MAX_TITLE_LENGTH + " символов");
        }

        if (!isEnumValue(Category.class, dto.getCategory())) {
            bindingResult.rejectValue("category", "Invalid", "Выберите категорию из списка");
        }
        if (!isEnumValue(Access.class, dto.getAccess())) {
            bindingResult.rejectValue("access", "Invalid", "Выберите уровень доступа из списка");
        }
        if (dto.getExpiration() == null || !Expiration.getDescriptions().contains(dto.getExpiration())) {
            bindingResult.rejectValue("expiration", "Invalid", "Выберите срок хранения из списка");
        }

        if (StringUtils.hasText(dto.getTag())) {
            String[] tags = dto.getTag().trim().split("\\s+");
            if (tags.length > MAX_TAGS) {
                bindingResult.rejectValue("tag", "Size", "Не более " + MAX_TAGS + " тегов");
            } else {
                for (String tag : tags) {
                    if (tag.length() > MAX_TAG_LENGTH) {
                        bindingResult.rejectValue("tag", "Size", "Каждый тег должен быть не длиннее " + MAX_TAG_LENGTH + " символов");
                        break;
                    }
                }
            }
        }
    }

    private <E extends Enum<E>> boolean isEnumValue(Class<E> enumType, String value) {
        if (!StringUtils.hasText(value)) {
            return false;
        }
        try {
            Enum.valueOf(enumType, value.trim().toUpperCase(Locale.ROOT));
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
