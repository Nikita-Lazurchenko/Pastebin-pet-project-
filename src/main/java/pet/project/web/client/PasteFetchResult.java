package pet.project.web.client;

import pet.project.web.dto.PasteView;

public record PasteFetchResult(PasteFetchOutcome outcome, PasteView paste) {
    public static PasteFetchResult success(PasteView paste) {
        return new PasteFetchResult(PasteFetchOutcome.SUCCESS, paste);
    }

    public static PasteFetchResult of(PasteFetchOutcome outcome) {
        return new PasteFetchResult(outcome, null);
    }
}
