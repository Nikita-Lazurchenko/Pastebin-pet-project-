package pet.project.web.controller;


import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import pet.project.paste.domain.*;
import pet.project.shared.domain.DisplayEnum;
import pet.project.paste.dto.PasteCreateDto;
import pet.project.paste.dto.PasteViewDto;
import pet.project.paste.service.PasteService;
import pet.project.paste.service.PasteTwoFactorAuthenticationService;
import pet.project.web.security.CurrentUserService;

import java.security.Principal;
import java.util.List;
import java.util.Locale;

@Controller
@RequiredArgsConstructor
public class HomeController{
    private static final int PAGE_NUMBER = 0;
    private static final int PAGE_SIZE = 5;
    private static final int MAX_PASTE_LENGTH = 1_000_000;
    private static final int MAX_TITLE_LENGTH = 128;
    private static final int MAX_TAG_LENGTH = 50;
    private static final int MAX_TAGS = 20;

    private final CurrentUserService currentUserService;
    private final PasteService pasteService;
    private final PasteTwoFactorAuthenticationService pasteTwoFactorAuthenticationService;

    @GetMapping("/")
    public String home(Model model, Principal principal) {
        OidcUser user = currentUser(principal);
        model.addAttribute("pasteCreation", new PasteCreateDto());
        addReferenceData(model);
        addPasteLists(model, currentUserService.id(user));
        return "home";
    }

    @PostMapping("/")
    public String savePaste(@ModelAttribute("pasteCreation") PasteCreateDto pasteCreateDto,
                            BindingResult bindingResult,
                            Model model,
                            Principal principal) {
        OidcUser user = currentUser(principal);
        validatePaste(pasteCreateDto, bindingResult);

        if (bindingResult.hasErrors()) {
            addReferenceData(model);
            addPasteLists(model, currentUserService.id(user));
            return "home";
        }

        Paste paste = pasteService.save(pasteCreateDto,
                currentUserService.id(user), currentUserService.username(user));
        return "redirect:/" + paste.getPasteHash();
    }

    @GetMapping("/{hash}")
    public String showPaste(@PathVariable("hash") String hash,
                            Principal principal,
                            Model model){
        OidcUser user = currentUser(principal);
        PasteViewDto pasteViewDto = pasteService.findByHash(hash);
        Access access = parseAccess(pasteViewDto.getAccess());

        if (access == Access.UNLISTED) {
            // Ссылка подтверждения привязана к email текущего пользователя.
            if (!pasteTwoFactorAuthenticationService.sendLinkToEmail(hash, currentUserService.email(user))) {
                return "redirect:/" + hash + "/two-factor-sent?error=true";
            }
            return "redirect:/" + hash + "/two-factor-sent";
        }

        if (access == Access.PRIVATE) {
            if (!currentUserService.id(user).equals(pasteViewDto.getUserId())) {
                return "redirect:/" + hash + "/private-paste";
            }
            addPasteToModel(model, user, pasteViewDto);
            return "show-paste";
        }

        addPasteToModel(model, user, pasteViewDto);
        return "show-paste";
    }

    @GetMapping("/{hash}/two-factor-sent")
    public String twoFactorSent(@PathVariable("hash") String hash,
                            @RequestParam(value = "error", required = false) String error,
                            Model model){
        if (error != null) {
            model.addAttribute("error", "Не удалось отправить письмо с подтверждением. Проверьте настройки почты или попробуйте позже.");
        }
        return "two-factor-sent";
    }

    @GetMapping("/{hash}/private-paste")
    public String privatePasteMessage(@PathVariable String hash){
        return "private-paste-message";
    }

    @GetMapping("/{hash}/2fa/{two_factor_hash}")
    public String showPaste(@PathVariable("hash") String hash,
                            @PathVariable("two_factor_hash") String twoFactorHash,
                            Principal principal,
                            Model model){
        OidcUser user = currentUser(principal);

        if (!pasteTwoFactorAuthenticationService
                .checkHashTwoFactorAuthentication(hash, twoFactorHash, currentUserService.email(user))) {
            return "redirect:/" + hash + "/2fa/wrong-two-factor-hash";
        }

        PasteViewDto pasteViewDto = pasteService.findByHash(hash);
        Access access = parseAccess(pasteViewDto.getAccess());
        if (access == Access.PRIVATE && !currentUserService.id(user).equals(pasteViewDto.getUserId())) {
            return "redirect:/" + hash + "/private-paste";
        }

        addPasteToModel(model, user, pasteViewDto);
        return "show-paste";
    }

    @GetMapping("/{hash}/2fa/wrong-two-factor-hash")
    public String wrongTwoFactorHash(@PathVariable String hash){
        return "wrong-two-factor-hash";
    }

    @GetMapping("/favicon.ico")
    @ResponseBody
    public void returnNoFavicon() {
        // Метод ничего не возвращает и просто гасит запрос браузера.
    }

    private OidcUser currentUser(Principal principal) {
        return (OidcUser) ((Authentication) principal).getPrincipal();
    }

    private void addReferenceData(Model model) {
        model.addAttribute("category", DisplayEnum.getDisplayNames(Category.class));
        model.addAttribute("expiration", Expiration.getDescriptions());
        model.addAttribute("access", DisplayEnum.getDisplayNames(Access.class));
    }

    private void addPasteToModel(Model model, OidcUser user, PasteViewDto pasteViewDto) {
        // Просмотр учитывается только после успешной проверки доступа.
        pasteService.registerView(pasteViewDto);

        model.addAttribute("title", pasteViewDto.getTitle());
        model.addAttribute("views", pasteViewDto.getViews());
        model.addAttribute("createdAtRelative", pasteViewDto.getCreatedAtRelative());
        model.addAttribute("text", pasteViewDto.getPaste());
        model.addAttribute("category", pasteViewDto.getCategory());
        model.addAttribute("tags", pasteViewDto.getTag());
        model.addAttribute("expiration", pasteViewDto.getExpiration());
        addPasteLists(model, currentUserService.id(user));
    }

    private void addPasteLists(Model model, Long userId) {
        List<PasteViewDto> authorPasteList = pasteService.getAuthorPastes(userId, PAGE_NUMBER, PAGE_SIZE);
        model.addAttribute("PublicAuthorPastes", authorPasteList);

        List<PasteViewDto> publicPasteList = pasteService.getPublicPastes(PAGE_NUMBER, PAGE_SIZE);
        model.addAttribute("PublicPastes", publicPasteList);
    }

    private Access parseAccess(String access) {
        try {
            return Access.valueOf(access.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalStateException("Unknown paste access: " + access, e);
        }
    }

    private void validatePaste(PasteCreateDto dto, BindingResult bindingResult) {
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
