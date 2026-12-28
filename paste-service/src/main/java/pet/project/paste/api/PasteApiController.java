package pet.project.paste.api;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pet.project.paste.domain.Paste;
import pet.project.paste.dto.PasteCreateDto;
import pet.project.paste.dto.PasteViewDto;
import pet.project.paste.service.PasteAccessService;
import pet.project.paste.service.PasteService;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping("/api/pastes")
@RequiredArgsConstructor
public class PasteApiController {
    private static final int MAX_PASTE_LENGTH = 1_000_000;
    private static final int MAX_TITLE_LENGTH = 128;
    private static final int MAX_TAG_LENGTH = 50;
    private static final int MAX_TAGS = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final PasteService pasteService;
    private final PasteAccessService pasteAccessService;

    @PostMapping
    public ResponseEntity<PasteCreatedResponse> create(@RequestBody(required = false) PasteCreateRequest request) {
        validateCreateRequest(request);
        PasteCreateDto dto = new PasteCreateDto();
        dto.setTitle(request.title().trim());
        dto.setPaste(request.paste());
        dto.setCategory(request.category());
        dto.setTag(request.tag());
        dto.setExpiration(request.expiration());
        dto.setAccess(request.access());

        Paste paste = pasteService.save(dto, request.authorId(), request.authorUsername().trim());
        return ResponseEntity.created(URI.create("/api/pastes/" + paste.getPasteHash()))
                .body(new PasteCreatedResponse(paste.getPasteHash()));
    }

    @GetMapping("/public")
    public List<PasteViewDto> getPublicPastes(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size) {
        validatePagination(page, size);
        return pasteService.getPublicPastes(page, size);
    }

    @GetMapping("/author/{authorId}")
    public List<PasteViewDto> getAuthorPastes(
            @PathVariable long authorId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "5") int size) {
        validatePagination(page, size);
        return pasteService.getAuthorPastes(authorId, page, size);
    }

    @GetMapping("/{hash}")
    public PasteViewDto view(
            @PathVariable String hash,
            @RequestParam(required = false) Long viewerId) {
        return pasteAccessService.view(hash, viewerId);
    }

    @PostMapping("/{hash}/access-link")
    public ResponseEntity<Void> sendAccessLink(
            @PathVariable String hash,
            @RequestBody(required = false) AccessLinkRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        pasteAccessService.sendAccessLink(hash, request.email());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{hash}/access")
    public PasteViewDto verifyAccess(
            @PathVariable String hash,
            @RequestBody(required = false) AccessRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        return pasteAccessService.verifyAccess(hash, request.email(), request.token(), request.viewerId());
    }

    private void validateCreateRequest(PasteCreateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        requireText(request.authorUsername(), "authorUsername");
        requireText(request.title(), "title");
        requireText(request.paste(), "paste");
        requireText(request.category(), "category");
        requireText(request.expiration(), "expiration");
        requireText(request.access(), "access");
        if (request.authorId() == null || request.authorId() <= 0) {
            throw new IllegalArgumentException("authorId must be positive");
        }
        if (request.title().length() > MAX_TITLE_LENGTH) {
            throw new IllegalArgumentException("title is too long");
        }
        if (request.paste().length() > MAX_PASTE_LENGTH) {
            throw new IllegalArgumentException("paste is too long");
        }
        if (StringUtils.hasText(request.tag())) {
            String[] tags = request.tag().trim().split("\\s+");
            if (tags.length > MAX_TAGS) {
                throw new IllegalArgumentException("too many tags");
            }
            for (String tag : tags) {
                if (tag.length() > MAX_TAG_LENGTH) {
                    throw new IllegalArgumentException("tag is too long");
                }
            }
        }
    }

    private void validatePagination(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("Invalid pagination parameters");
        }
    }

    private void requireText(String value, String field) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
