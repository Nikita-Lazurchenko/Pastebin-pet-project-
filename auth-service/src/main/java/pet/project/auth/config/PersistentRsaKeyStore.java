package pet.project.auth.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.RSAKey;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.x509.X509V3CertificateGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.security.auth.x500.X500Principal;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Objects;

/**
 * Постоянное хранилище RSA-ключа, которым подписываются JWT (access/id/refresh-токены
 * в self-contained формате). Ключ генерируется один раз и сохраняется в PKCS12-keystore;
 * при следующих стартах загружается тот же ключ, поэтому kid и подписи остаются стабильными,
 * а выданные ранее токены продолжают проверяться после рестарта.
 *
 * <p>Kid вычисляется как RFC 7638 JWK thumbprint (SHA-256) от ключевого материала,
 * поэтому не хранится отдельно и не меняется между перезапусками.</p>
 *
 * <p>Если файл keystore уже существует, но не читается (неверный пароль, повреждён,
 * нет нужного alias), приложение падает при старте с понятной ошибкой и НЕ перезаписывает
 * существующий ключ — иначе все выданные refresh-токены и access-токены стали бы
 * невалидными без предупреждения.</p>
 */
public final class PersistentRsaKeyStore {
    private static final Logger log = LoggerFactory.getLogger(PersistentRsaKeyStore.class);

    public static final int KEY_SIZE = 2048;

    private static final String KEYSTORE_TYPE = "PKCS12";
    private static final String KEY_ALGORITHM = "RSA";
    private static final String SIGNATURE_ALGORITHM = "SHA256withRSA";
    private static final String CERTIFICATE_DN = "CN=pastebin-auth";
    private static final Duration CERTIFICATE_VALIDITY = Duration.ofDays(3650);
    private static final String BC_PROVIDER = "BC";

    private final Path keystorePath;
    private final String alias;
    private final RSAKey rsaKey;

    private PersistentRsaKeyStore(Path keystorePath, String alias, RSAKey rsaKey) {
        this.keystorePath = keystorePath;
        this.alias = alias;
        this.rsaKey = rsaKey;
    }

    /**
     * Загружает ключ из PKCS12-keystore или создаёт новый keystore с только что
     * сгенерированным RSA-ключом, если файла ещё нет.
     *
     * @param keystorePath путь к PKCS12-файлу (родительские каталоги создаются при необходимости)
     * @param password пароль keystore и приватного ключа
     * @param alias alias ключевой записи в keystore
     */
    public static PersistentRsaKeyStore loadOrCreate(Path keystorePath, char[] password, String alias) {
        Objects.requireNonNull(keystorePath, "keystorePath");
        Objects.requireNonNull(password, "password");
        if (password.length == 0) {
            throw new IllegalArgumentException("Пароль PKCS12-keystore не должен быть пустым");
        }
        if (alias == null || alias.isBlank()) {
            throw new IllegalArgumentException("Alias ключа в PKCS12-keystore не должен быть пустым");
        }

        Path path = keystorePath.toAbsolutePath().normalize();
        try {
            if (Files.exists(path)) {
                RSAKey existing = load(path, password, alias);
                log.info("Loaded RSA JWT signing key from keystore {} (alias={}, kid={})",
                        path, alias, existing.getKeyID());
                return new PersistentRsaKeyStore(path, alias, existing);
            }
            RSAKey created = create(path, password, alias);
            log.info("Generated RSA JWT signing key at first start and saved it to {} (alias={}, kid={})",
                    path, alias, created.getKeyID());
            return new PersistentRsaKeyStore(path, alias, created);
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("Не удалось загрузить или создать RSA-keystore " + path
                    + " (проверьте AUTH_JWK_KEYSTORE_PATH/AUTH_JWK_KEYSTORE_PASSWORD/AUTH_JWK_KEY_ALIAS)", e);
        }
    }

    public RSAKey rsaKey() {
        return rsaKey;
    }

    public String keyId() {
        return rsaKey.getKeyID();
    }

    public Path keystorePath() {
        return keystorePath;
    }

    public String alias() {
        return alias;
    }

    private static RSAKey load(Path path, char[] password, String alias) throws IOException, GeneralSecurityException {
        KeyStore keyStore = KeyStore.getInstance(KEYSTORE_TYPE);
        try (InputStream in = Files.newInputStream(path)) {
            keyStore.load(in, password);
        }
        if (!keyStore.containsAlias(alias)) {
            throw new IllegalStateException("PKCS12-keystore " + path + " не содержит ключевой записи с alias '"
                    + alias + "'. Существующий ключ не будет перезаписан; укажите верный AUTH_JWK_KEY_ALIAS "
                    + "или смонтируйте корректный keystore.");
        }
        Key key = keyStore.getKey(alias, password);
        Certificate certificate = keyStore.getCertificate(alias);
        if (!(key instanceof RSAPrivateKey privateKey)) {
            throw new IllegalStateException("Запись '" + alias + "' в " + path + " не является RSA-приватным ключом");
        }
        if (certificate == null || !(certificate.getPublicKey() instanceof RSAPublicKey publicKey)) {
            throw new IllegalStateException("Запись '" + alias + "' в " + path
                    + " не содержит X.509-сертификата с RSA-публичным ключом");
        }
        return toRsaKey(publicKey, privateKey);
    }

    private static RSAKey create(Path path, char[] password, String alias) throws IOException, GeneralSecurityException {
        Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        KeyPair keyPair = generateKeyPair();
        X509Certificate certificate = selfSignedCertificate(keyPair);

        KeyStore keyStore = KeyStore.getInstance(KEYSTORE_TYPE);
        keyStore.load(null, password);
        keyStore.setKeyEntry(alias, keyPair.getPrivate(), password, new Certificate[]{certificate});
        writeAtomically(path, keyStore, password);

        return toRsaKey((RSAPublicKey) keyPair.getPublic(), (RSAPrivateKey) keyPair.getPrivate());
    }

    private static KeyPair generateKeyPair() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(KEY_ALGORITHM);
        generator.initialize(KEY_SIZE, new SecureRandom());
        return generator.generateKeyPair();
    }

    /**
     * Самоподписанный сертификат нужен только потому, что PKCS12-хранилище Java требует
     * цепочку сертификатов для приватного ключа. Он не используется для проверки TLS
     * и не участвует в проверке JWT (JWT подписываются и проверяются по RSA-ключу/JWKS).
     */
    @SuppressWarnings("deprecation")
    private static X509Certificate selfSignedCertificate(KeyPair keyPair) throws GeneralSecurityException {
        ensureBouncyCastleProvider();
        X509V3CertificateGenerator generator = new X509V3CertificateGenerator();
        generator.setSerialNumber(new BigInteger(63, new SecureRandom()).add(BigInteger.ONE));
        X500Principal distinguishedName = new X500Principal(CERTIFICATE_DN);
        generator.setIssuerDN(distinguishedName);
        generator.setSubjectDN(distinguishedName);
        Instant now = Instant.now();
        generator.setNotBefore(Date.from(now.minus(Duration.ofDays(1))));
        generator.setNotAfter(Date.from(now.plus(CERTIFICATE_VALIDITY)));
        generator.setPublicKey(keyPair.getPublic());
        generator.setSignatureAlgorithm(SIGNATURE_ALGORITHM);
        return generator.generate((PrivateKey) keyPair.getPrivate(), BC_PROVIDER);
    }

    private static synchronized void ensureBouncyCastleProvider() {
        if (Security.getProvider(BC_PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    private static void writeAtomically(Path path, KeyStore keyStore, char[] password) throws IOException, GeneralSecurityException {
        Path parent = path.getParent();
        Path temp = Files.createTempFile(parent, path.getFileName().toString(), ".tmp");
        try {
            try (OutputStream out = Files.newOutputStream(temp)) {
                keyStore.store(out, password);
            }
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static RSAKey toRsaKey(RSAPublicKey publicKey, RSAPrivateKey privateKey) {
        try {
            return new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyIDFromThumbprint()
                    .build();
        } catch (JOSEException e) {
            throw new IllegalStateException("Не удалось вычислить JWK thumbprint для RSA-ключа", e);
        }
    }
}
