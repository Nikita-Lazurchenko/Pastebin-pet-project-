package pet.project.database.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pet.project.database.entity.User;

import java.util.Optional;


@Slf4j
@Repository
@RequiredArgsConstructor
public class UserRepository {
    private final EntityManager entityManager;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public User save(User user) {
        if (user.getId() == null) {
            entityManager.persist(user);
            return user;
        } else {
            return entityManager.merge(user);
        }
    }

    @Transactional(readOnly = true)
    public Optional<User> findById(Long id) {
        return Optional.ofNullable(entityManager.find(User.class, id));
    }

    @Transactional(readOnly = true)
    public Optional<User> findUserByUsername(String username){
        return entityManager.createQuery(
                        "SELECT u FROM User u WHERE u.username = :username",
                        User.class)
                .setParameter("username",username)
                .getResultStream()
                .findFirst();
    }

    @Transactional(readOnly = true)
    public boolean existsByUsername(String username) {
        return entityManager.createQuery(
                        "SELECT COUNT(u) FROM User u WHERE u.username = :username",
                        Long.class)
                .setParameter("username", username)
                .getSingleResult() > 0;
    }

    @Transactional(readOnly = true)
    public boolean existsByEmail(String email) {
        return entityManager.createQuery(
                        "SELECT COUNT(u) FROM User u WHERE u.email = :email",
                        Long.class)
                .setParameter("email", email)
                .getSingleResult() > 0;
    }

    @Transactional
    public int updateUserPassword(String username, String newPassword) {
        return entityManager.createQuery("UPDATE User SET password = :password WHERE username = :username")
                .setParameter("password", newPassword)
                .setParameter("username", username)
                .executeUpdate();
    }

    @Transactional
    public void refreshAllUserRatings() {

        String sql = """
         WITH GlobalStats AS (
             SELECT COALESCE(NULLIF(AVG(views), 0), 1.0) AS avg_all_pastes
             FROM pastebin.pastes
         ),
         UserStats AS (
             SELECT
                 user_id,
                 SUM(views) AS total_views,
                 AVG(views) AS avg_user_views,
                 GREATEST(EXTRACT(EPOCH FROM (NOW() - MAX(created_at))) / 86400.0, 0.0) AS days_diff
             FROM pastebin.pastes
             GROUP BY user_id
         ),
         CalculatedRatings AS (
             SELECT
                 u.id AS user_id,
                 COALESCE(
                     LEAST(10.0,
                         LOG10(GREATEST(us.total_views, 0) + 1) *
                         (1.0 + (us.avg_user_views / gs.avg_all_pastes)) * 0.5 *
                         EXP(-us.days_diff / 30.0)
                     ),
                     0.0
                 ) AS new_rating
             FROM pastebin.users u
             CROSS JOIN GlobalStats gs
             LEFT JOIN UserStats us ON us.user_id = u.id
         )
         UPDATE pastebin.users u
         SET rating = cr.new_rating
         FROM CalculatedRatings cr
         WHERE u.id = cr.user_id
           AND ABS(COALESCE(u.rating, -1.0) - cr.new_rating) > 0.001;
        """;

        jdbcTemplate.update(sql);
    }
}
