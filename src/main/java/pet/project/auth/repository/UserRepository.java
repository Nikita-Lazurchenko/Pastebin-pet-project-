package pet.project.auth.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pet.project.auth.domain.User;

import java.util.Optional;


@Repository
@RequiredArgsConstructor
public class UserRepository {
    private final EntityManager entityManager;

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

}
