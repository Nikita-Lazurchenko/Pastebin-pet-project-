package pet.project.analytics.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import pet.project.analytics.repository.RatingRepository;

@Slf4j
@Service
@RequiredArgsConstructor
public class RatingService {
    private final RatingRepository ratingRepository;

    @Scheduled(cron = "0 0 0 * * *")
    public void refreshAllAuthorRatings() {
        try {
            ratingRepository.refreshAllAuthorRatings();
        } catch (RuntimeException e) {
            log.error("Author ratings refresh failed", e);
            throw new IllegalStateException("Author ratings refresh failed", e);
        }
    }
}
