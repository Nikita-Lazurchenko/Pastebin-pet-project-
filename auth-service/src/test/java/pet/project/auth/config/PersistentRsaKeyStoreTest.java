package pet.project.auth.config;

import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверяет, что RSA-ключ подписи JWT генерируется один раз, сохраняется в настоящий
 * PKCS12-keystore и после "рестарта" (нового экземпляра PersistentRsaKeyStore) загружается
 * тот же ключ с тем же kid.
 */
class PersistentRsaKeyStoreTest {
    private static final char[] PASSWORD = "test-keystore-password".toCharArray();
    private static final String ALIAS = "auth-jwk";

    @TempDir
    Path tempDir;

    @Test
    void createsPkcs12KeystoreAndReloadsSameKeyWithStableKid() throws Exception {
        Path path = tempDir.resolve("nested/data/auth-jwk.p12");
        assertFalse(Files.exists(path));

        PersistentRsaKeyStore first = PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS);

        assertTrue(Files.isRegularFile(path), "keystore должен быть создан на диске");
        assertTrue(Files.size(path) > 0);
        RSAKey firstKey = first.rsaKey();
        assertNotNull(firstKey.getKeyID());
        assertEquals(2048, firstKey.size());
        assertEquals(ALIAS, first.alias());
        assertEquals(path.toAbsolutePath().normalize(), first.keystorePath());

        // На диске — стандартный PKCS12 с PrivateKeyEntry и сертификатом (читается JDK KeyStore и keytool).
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(path)) {
            keyStore.load(in, PASSWORD);
        }
        assertTrue(keyStore.isKeyEntry(ALIAS));
        assertNotNull(keyStore.getCertificate(ALIAS));
        assertNotNull(keyStore.getKey(ALIAS, PASSWORD));

        // Имитация рестарта: новый экземпляр читает тот же файл.
        PersistentRsaKeyStore second = PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS);
        RSAKey secondKey = second.rsaKey();

        assertEquals(firstKey.getKeyID(), secondKey.getKeyID(), "kid должен быть стабилен между стартами");
        assertEquals(firstKey.toRSAPublicKey().getModulus(), secondKey.toRSAPublicKey().getModulus());
        assertEquals(firstKey.toRSAPublicKey().getPublicExponent(), secondKey.toRSAPublicKey().getPublicExponent());
        assertEquals(firstKey.toRSAPrivateKey().getModulus(), secondKey.toRSAPrivateKey().getModulus());
        assertEquals(firstKey.toRSAPrivateKey().getPrivateExponent(), secondKey.toRSAPrivateKey().getPrivateExponent());
        assertEquals(firstKey.toRSAPrivateKey().getModulus(),
                ((RSAPublicKey) keyStore.getCertificate(ALIAS).getPublicKey()).getModulus());
        assertTrue(keyStore.getKey(ALIAS, PASSWORD) instanceof RSAPrivateKey);

        // Файл не перезаписан при повторной загрузке.
        byte[] afterReload = Files.readAllBytes(path);
        PersistentRsaKeyStore third = PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS);
        assertEquals(firstKey.getKeyID(), third.rsaKey().getKeyID());
        assertTrue(java.util.Arrays.equals(afterReload, Files.readAllBytes(path)));
    }

    @Test
    void generatesNewKeyForNewKeystore() throws Exception {
        RSAKey first = PersistentRsaKeyStore.loadOrCreate(tempDir.resolve("first.p12"), PASSWORD, ALIAS).rsaKey();
        RSAKey second = PersistentRsaKeyStore.loadOrCreate(tempDir.resolve("second.p12"), PASSWORD, ALIAS).rsaKey();

        assertNotEquals(first.getKeyID(), second.getKeyID());
        assertNotEquals(first.toRSAPublicKey().getModulus(), second.toRSAPublicKey().getModulus());
    }

    @Test
    void doesNotOverwriteExistingKeystoreWhenAliasIsMissing() throws Exception {
        Path path = tempDir.resolve("auth-jwk.p12");
        String kid = PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS).rsaKey().getKeyID();
        byte[] original = Files.readAllBytes(path);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, "other-alias"));

        assertTrue(error.getMessage().contains("other-alias"));
        assertTrue(java.util.Arrays.equals(original, Files.readAllBytes(path)), "существующий keystore не должен перезаписываться");
        // Старый ключ по-прежнему загружается.
        assertEquals(kid, PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS).rsaKey().getKeyID());
    }

    @Test
    void failsClearlyOnWrongPasswordWithoutReplacingKeystore() throws Exception {
        Path path = tempDir.resolve("auth-jwk.p12");
        String kid = PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS).rsaKey().getKeyID();
        byte[] original = Files.readAllBytes(path);

        assertThrows(IllegalStateException.class,
                () -> PersistentRsaKeyStore.loadOrCreate(path, "wrong-password".toCharArray(), ALIAS));

        assertTrue(java.util.Arrays.equals(original, Files.readAllBytes(path)));
        assertEquals(kid, PersistentRsaKeyStore.loadOrCreate(path, PASSWORD, ALIAS).rsaKey().getKeyID());
    }
}
