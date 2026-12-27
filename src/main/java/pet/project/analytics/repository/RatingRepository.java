package pet.project.analytics.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
public class RatingRepository {
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public void refreshAllAuthorRatings() {
        String sql = """
            DELETE FROM pastebin.author_ratings;

            WITH GlobalStats AS (
                SELECT COALESCE(NULLIF(AVG(COALESCE(views, 0)), 0), 1.0) AS avg_all_pastes
                FROM pastebin.pastes
            ),
            AuthorStats AS (
                SELECT
                    author_id,
                    SUM(COALESCE(views, 0)) AS total_views,
                    AVG(COALESCE(views, 0)) AS avg_author_views,
                    GREATEST(EXTRACT(EPOCH FROM (NOW() - MAX(created_at))) / 86400.0, 0.0) AS days_diff
                FROM pastebin.pastes
                GROUP BY author_id
            )
            INSERT INTO pastebin.author_ratings(user_id, rating, updated_at)
            SELECT
                a.author_id,
                COALESCE(
                    LEAST(10.0,
                        LOG10(GREATEST(a.total_views, 0) + 1) *
                        (1.0 + (a.avg_author_views / gs.avg_all_pastes)) * 0.5 *
                        EXP(-a.days_diff / 30.0)
                    ),
                    0.0
                ) AS rating,
                NOW()
            FROM AuthorStats a
            CROSS JOIN GlobalStats gs
            ON CONFLICT (user_id) DO UPDATE
            SET rating = EXCLUDED.rating, updated_at = EXCLUDED.updated_at
            """;
        jdbcTemplate.update(sql);
    }
}
