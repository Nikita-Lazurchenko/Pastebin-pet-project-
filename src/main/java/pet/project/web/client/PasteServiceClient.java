package pet.project.web.client;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import pet.project.web.dto.PasteForm;
import pet.project.web.dto.PasteView;

import java.util.Arrays;
import java.util.List;

@Slf4j
@Component
public class PasteServiceClient {
    private static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final RestClient client;

    public PasteServiceClient(
            @Value("${paste-service.url:http://localhost:9100}") String baseUrl,
            @Value("${paste-service.internal-token:pastebin-internal-token}") String internalToken) {
        this.client = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader(INTERNAL_TOKEN_HEADER, internalToken)
                .build();
    }

    public PasteCreateResult createPaste(PasteForm form, Long authorId, String authorUsername) {
        try {
            CreatedPasteResponse response = client.post()
                    .uri("/api/pastes")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CreatePasteRequest(
                            form.getTitle(),
                            form.getPaste(),
                            form.getCategory(),
                            form.getTag(),
                            form.getExpiration(),
                            form.getAccess(),
                            authorId,
                            authorUsername))
                    .retrieve()
                    .body(CreatedPasteResponse.class);
            if (response == null || response.hash() == null || response.hash().isBlank()) {
                log.warn("Paste service returned an empty create response");
                return PasteCreateResult.failure();
            }
            return PasteCreateResult.success(response.hash());
        } catch (RestClientResponseException e) {
            log.warn("Paste creation failed with HTTP {}", e.getStatusCode().value());
            return PasteCreateResult.failure();
        } catch (RuntimeException e) {
            log.warn("Paste service is unavailable during paste creation: {}", e.getMessage());
            return PasteCreateResult.failure();
        }
    }

    public PasteFetchResult findPaste(String hash, Long viewerId) {
        try {
            PasteView paste = client.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/pastes/{hash}")
                            .queryParam("viewerId", viewerId)
                            .build(hash))
                    .retrieve()
                    .body(PasteView.class);
            return paste != null
                    ? PasteFetchResult.success(paste)
                    : PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE);
        } catch (RestClientResponseException e) {
            return switch (e.getStatusCode().value()) {
                case 404 -> PasteFetchResult.of(PasteFetchOutcome.NOT_FOUND);
                case 403 -> PasteFetchResult.of(PasteFetchOutcome.PRIVATE_PASTE);
                case 428 -> PasteFetchResult.of(PasteFetchOutcome.TWO_FACTOR_REQUIRED);
                default -> {
                    log.warn("Paste lookup failed with HTTP {}", e.getStatusCode().value());
                    yield PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE);
                }
            };
        } catch (RuntimeException e) {
            log.warn("Paste service is unavailable during lookup: {}", e.getMessage());
            return PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE);
        }
    }

    public PasteFetchResult verifyTwoFactor(String hash, String token, String email, Long viewerId) {
        try {
            PasteView paste = client.post()
                    .uri("/api/pastes/{hash}/access", hash)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AccessRequest(email, token, viewerId))
                    .retrieve()
                    .body(PasteView.class);
            return paste != null
                    ? PasteFetchResult.success(paste)
                    : PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE);
        } catch (RestClientResponseException e) {
            return switch (e.getStatusCode().value()) {
                case 401 -> PasteFetchResult.of(PasteFetchOutcome.INVALID_TWO_FACTOR);
                case 403 -> PasteFetchResult.of(PasteFetchOutcome.PRIVATE_PASTE);
                case 404 -> PasteFetchResult.of(PasteFetchOutcome.NOT_FOUND);
                default -> {
                    log.warn("Paste 2FA verification failed with HTTP {}", e.getStatusCode().value());
                    yield PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE);
                }
            };
        } catch (RuntimeException e) {
            log.warn("Paste service is unavailable during 2FA verification: {}", e.getMessage());
            return PasteFetchResult.of(PasteFetchOutcome.SERVICE_UNAVAILABLE);
        }
    }

    public boolean sendAccessLink(String hash, String email) {
        try {
            client.post()
                    .uri("/api/pastes/{hash}/access-link", hash)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new AccessLinkRequest(email))
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientResponseException e) {
            log.warn("Could not send paste access link: HTTP {}", e.getStatusCode().value());
            return false;
        } catch (RuntimeException e) {
            log.warn("Paste service is unavailable while sending access link: {}", e.getMessage());
            return false;
        }
    }

    public List<PasteView> getAuthorPastes(long authorId, int pageNumber, int pageSize) {
        try {
            PasteView[] pastes = client.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/pastes/author/{authorId}")
                            .queryParam("page", pageNumber)
                            .queryParam("size", pageSize)
                            .build(authorId))
                    .retrieve()
                    .body(PasteView[].class);
            return pastes != null ? Arrays.asList(pastes) : List.of();
        } catch (RuntimeException e) {
            log.warn("Could not load author pastes: {}", e.getMessage());
            return List.of();
        }
    }

    public List<PasteView> getPublicPastes(int pageNumber, int pageSize) {
        try {
            PasteView[] pastes = client.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/pastes/public")
                            .queryParam("page", pageNumber)
                            .queryParam("size", pageSize)
                            .build())
                    .retrieve()
                    .body(PasteView[].class);
            return pastes != null ? Arrays.asList(pastes) : List.of();
        } catch (RuntimeException e) {
            log.warn("Could not load public pastes: {}", e.getMessage());
            return List.of();
        }
    }

    private record CreatePasteRequest(
            String title,
            String paste,
            String category,
            String tag,
            String expiration,
            String access,
            Long authorId,
            String authorUsername) {
    }

    private record CreatedPasteResponse(String hash) {
    }

    private record AccessRequest(String email, String token, Long viewerId) {
    }

    private record AccessLinkRequest(String email) {
    }
}
