package com.linkpulse.shared.config;

import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/** The key that signs access tokens (ADR-002). Starts only the key configuration: no database. */
class JwtKeyConfigTests {

    private static final KeyPair RSA_2048 = keyPair("RSA", 2048);
    private static final String PEM = pem("PRIVATE KEY", RSA_2048);

    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withUserConfiguration(Properties.class, JwtKeyConfig.class)
            .withPropertyValues("app.base-url=http://localhost", "app.short-base-url=http://localhost");

    @Configuration
    @EnableConfigurationProperties(AppProperties.class)
    static class Properties {
    }

    @Test
    void configuredKeyIsUsedWithItsPublicHalf() {
        RSAKey key = startWith("prod", PEM);

        assertThat(privateKeyOf(key)).isEqualTo(RSA_2048.getPrivate().getEncoded());
        assertThat(publicKeyOf(key)).isEqualTo(RSA_2048.getPublic().getEncoded());
        assertThat(key.getAlgorithm().getName()).isEqualTo("RS256");
        assertThat(key.getKeyUse()).isEqualTo(KeyUse.SIGNATURE);
    }

    /** Several instances and restarts must agree on the id, and a new key must get a new one. */
    @Test
    void keyIdDependsOnlyOnTheKey() {
        String kid = startWith("prod", PEM).getKeyID();

        assertThat(kid).isNotBlank().isEqualTo(startWith("prod", PEM).getKeyID());
        assertThat(startWith("prod", pem("PRIVATE KEY", keyPair("RSA", 2048))).getKeyID()).isNotEqualTo(kid);
    }

    /** Many hosting dashboards and .env files only take one line, with \n written out. */
    @Test
    void keyMayBeOnOneLine() {
        assertThat(privateKeyOf(startWith("prod", PEM.replace("\n", "\\n"))))
                .isEqualTo(RSA_2048.getPrivate().getEncoded());
    }

    @Test
    void devGeneratesANewKeyAtEveryStart() {
        RSAKey first = startWith("dev", "");
        RSAKey second = startWith("dev", "");

        assertThat(first.isPrivate()).isTrue();
        assertThat(first.size()).isEqualTo(2048);
        assertThat(first.getKeyID()).isNotEqualTo(second.getKeyID());
    }

    /** Set but empty, which the "variable is missing" check doesn't notice. */
    @ParameterizedTest
    @ValueSource(strings = {"prod", "staging", "dev,prod"})
    void deploymentsDoNotStartWithoutAKey(String profiles) {
        assertStartupFails(profiles, "", "JWT_PRIVATE_KEY", "must be set");
    }

    static Stream<Arguments> unusableKeys() {
        return Stream.of(
                arguments("not a key", "hello", "PEM"),
                arguments("damaged", "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----", "RSA"),
                arguments("old format", pem("RSA PRIVATE KEY", RSA_2048), "openssl pkcs8"),
                arguments("public key", PEM.replace("PRIVATE", "PUBLIC"), "PEM"),
                arguments("not RSA", pem("PRIVATE KEY", keyPair("EC", 256)), "RSA"),
                arguments("too short", pem("PRIVATE KEY", keyPair("RSA", 1024)), "2048"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableKeys")
    void unusableKeyStopsStartupWithAClearMessage(String name, String key, String hint) {
        assertStartupFails("dev", key, "JWT_PRIVATE_KEY", hint);
    }

    @Test
    void settingsDoNotPrintTheKey() {
        assertThat(new AppProperties("http://a", "http://b", PEM).toString())
                .contains("http://a").doesNotContain(PEM.substring(40, 80));
    }

    private RSAKey startWith(String profile, String key) {
        AtomicReference<RSAKey> started = new AtomicReference<>();
        app.withPropertyValues("spring.profiles.active=" + profile, "app.jwt-private-key=" + key)
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(RSAKey.class);
                    started.set(context.getBean(RSAKey.class));
                });
        return started.get();
    }

    private void assertStartupFails(String profiles, String key, String... messageParts) {
        app.withPropertyValues("spring.profiles.active=" + profiles, "app.jwt-private-key=" + key)
                .run(context -> {
                    assertThat(context).hasFailed();
                    Throwable root = context.getStartupFailure();
                    StringBuilder messages = new StringBuilder();
                    for (Throwable t = root; t != null; t = t.getCause()) {
                        messages.append(t.getMessage()).append('\n');
                    }
                    assertThat(messages.toString()).contains(messageParts);
                    if (key.length() > 100) {
                        assertThat(messages.toString()).doesNotContain(key.substring(60, 90));
                    }
                });
    }

    private static byte[] privateKeyOf(RSAKey key) {
        try {
            return key.toPrivateKey().getEncoded();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static byte[] publicKeyOf(RSAKey key) {
        try {
            return key.toPublicKey().getEncoded();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static KeyPair keyPair(String algorithm, int size) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
            generator.initialize(size);
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String pem(String label, KeyPair keys) {
        return "-----BEGIN " + label + "-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(keys.getPrivate().getEncoded())
                + "\n-----END " + label + "-----\n";
    }
}
