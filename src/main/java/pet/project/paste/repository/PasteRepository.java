package pet.project.paste.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pet.project.paste.domain.Access;
import pet.project.paste.domain.Paste;
import pet.project.paste.dto.CachedPasteDto;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;


@Repository
@RequiredArgsConstructor
public class PasteRepository{
    private final EntityManager entityManager;
    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public Paste save(Paste paste) {
        if (paste.getId() == null) {
            entityManager.persist(paste);
            return paste;
        } else {
            return entityManager.merge(paste);
        }
    }

    @Transactional
    public Optional<Paste> findByHash(String hash){
        return entityManager.createQuery(
                "SELECT p FROM Paste p WHERE p.pasteHash = :hash", Paste.class)
                .setParameter("hash",hash)
                .getResultList()
                .stream()
                .findFirst();
    }

    @Transactional
    public List<String> deleteAllExpiredPastes() {
        LocalDateTime now = LocalDateTime.now();

        List<String> pastesHash = entityManager
                .createQuery("SELECT p.pasteHash FROM Paste p WHERE p.deletedAt < :now", String.class)
                .setParameter("now", now)
                .getResultList();

        if (!pastesHash.isEmpty()) {
            entityManager.createQuery("DELETE FROM Paste p WHERE p.pasteHash IN :ids")
                    .setParameter("ids", pastesHash)
                    .executeUpdate();
        }

        return pastesHash;
    }

    @Transactional
    public void updateViewsBatch(Map<String, Long> viewsMap) {
        if (viewsMap.isEmpty()) return;

        List<String> hashes = new ArrayList<>(viewsMap.keySet());
        String sql = "UPDATE pastebin.pastes SET views = COALESCE(views, 0) + ? WHERE paste_hash = ?";

        jdbcTemplate.batchUpdate(sql, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement preparedStatement, int i) throws SQLException {
                String hash = hashes.get(i);
                preparedStatement.setLong(1, viewsMap.get(hash));
                preparedStatement.setString(2, hash);
            }

            @Override
            public int getBatchSize() {
                return hashes.size();
            }
        });
    }

    @Transactional(readOnly = true)
    public List<Paste> getPublicPastes(int pageNumber, int pageSize) {
        String jpql = "SELECT p FROM Paste p WHERE p.access = :access AND p.deletedAt > :now ORDER BY p.createdAt DESC";

        return entityManager.createQuery(jpql,Paste.class)
                .setParameter("access", Access.PUBLIC)
                .setParameter("now", LocalDateTime.now())
                .setFirstResult(pageNumber * pageSize)
                .setMaxResults(pageSize)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<Paste> getAuthorPastes(Long authorId, int pageNumber, int pageSize) {
        String jpql = "SELECT p FROM Paste p WHERE p.authorId = :authorId AND p.deletedAt > :now ORDER BY p.createdAt DESC";

        return entityManager.createQuery(jpql,Paste.class)
                .setParameter("authorId", authorId)
                .setParameter("now", LocalDateTime.now())
                .setFirstResult(pageNumber * pageSize)
                .setMaxResults(pageSize)
                .getResultList();
    }

    @Transactional(readOnly = true)
    public List<CachedPasteDto> findTopPopularPastes(int limit) {
        String selectTopSql = """
            SELECT p.id, p.paste_hash, p.category, array_to_string(p.tags, ', ') AS tags, p.expiration,
                   p.access, p.created_at, p.deleted_at,
                   p.title, p.views, COALESCE(r.rating, 0.0) AS rating,
                   p.author_id, p.author_username
            FROM pastebin.pastes p
            LEFT JOIN pastebin.author_ratings r ON r.user_id = p.author_id
            WHERE r.rating > 7
              AND p.access != 'PRIVATE'
              AND (p.deleted_at IS NULL OR p.deleted_at > NOW())
            ORDER BY r.rating DESC, p.views DESC, p.created_at DESC
            LIMIT ?
            """;

        return jdbcTemplate.query(
                selectTopSql,
                (rs, rowNum) -> {
                    LocalDateTime createdAt = rs.getObject("created_at", LocalDateTime.class);
                    LocalDateTime deletedAt = rs.getObject("deleted_at", LocalDateTime.class);
                    ZoneId zone = ZoneId.systemDefault();
                    return new CachedPasteDto(
                            rs.getLong("id"),
                            rs.getString("paste_hash"),
                            rs.getString("category"),
                            rs.getString("tags"),
                            rs.getString("expiration"),
                            rs.getString("access"),
                            createdAt != null ? createdAt.atZone(zone).toInstant() : null,
                            deletedAt != null ? deletedAt.atZone(zone).toInstant() : null,
                            rs.getString("title"),
                            rs.getLong("views"),
                            rs.getDouble("rating"),
                            rs.getLong("author_id"),
                            rs.getString("author_username")
                    );
                },
                limit
        );
    }

}
