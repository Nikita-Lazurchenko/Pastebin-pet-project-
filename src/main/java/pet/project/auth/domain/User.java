package pet.project.auth.domain;

import jakarta.persistence.*;
import lombok.*;
import pet.project.shared.persistence.BaseEntity;

@Data
@EqualsAndHashCode(of = {"email","username"})
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(schema = "pastebin", name = "users")
public class User implements BaseEntity<Long> {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String firstname;

    @Column(nullable = false)
    private String lastname;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String password;

    @Enumerated(EnumType.STRING)
    private Role role;
}
