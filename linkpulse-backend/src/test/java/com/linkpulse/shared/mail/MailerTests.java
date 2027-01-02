package com.linkpulse.shared.mail;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetupTest;
import jakarta.mail.internet.MimeMessage;
import org.assertj.core.util.Throwables;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.mail.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/** Uses the mail settings of the real profile files, and a mail server that runs inside the test. */
class MailerTests {

    private static final String TO = "new@acme.test";

    /** Without encryption, like Mailpit. */
    private final GreenMail server = new GreenMail(ServerSetupTest.SMTP.dynamicPort().setStartTlsEnabled(false));

    private final ApplicationContextRunner app = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withConfiguration(AutoConfigurations.of(
                    PropertyPlaceholderAutoConfiguration.class, MailSenderAutoConfiguration.class))
            .withUserConfiguration(Mailer.class);

    @BeforeEach
    void startServer() {
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void anEmailArrivesAsWritten() {
        inDev(server.getSmtp().getPort(), mailer ->
                mailer.send(TO, "Zoë invited you to Café", "Olá!\n\nhttp://localhost:3000/invite/abc_-123"));

        MimeMessage email = onlyEmail();
        assertThat(header(email, "From")).isEqualTo("Linkpulse <no-reply@linkpulse.local>");
        assertThat(header(email, "To")).isEqualTo(TO);
        assertThat(subject(email)).isEqualTo("Zoë invited you to Café");
        assertThat(text(email)).isEqualTo("Olá!\n\nhttp://localhost:3000/invite/abc_-123");
    }

    /** Subjects will contain names that users choose, such as a workspace's. */
    @Test
    void aSubjectCannotAddHeadersOrText() {
        inDev(server.getSmtp().getPort(), mailer ->
                mailer.send(TO, "Join us\r\nBcc: spy@evil.test\r\n\r\nClick here", "The real text"));

        MimeMessage email = onlyEmail();
        assertThat(header(email, "Bcc")).isNull();
        assertThat(text(email)).isEqualTo("The real text");
    }

    /** Emails carry invitation links, and the login to the mail server is a password. */
    @Test
    void prodNeverSendsOverAnUnencryptedConnection() {
        inProd(prodSettings(), mailer -> assertThatThrownBy(() -> mailer.send(TO, "Hello", "Text"))
                .isInstanceOf(MailException.class)
                .hasStackTraceContaining("STARTTLS is required"));

        assertThat(server.getReceivedMessages()).isEmpty();
    }

    @Test
    void prodSendsOverAnEncryptedConnectionToAServerItCanTrust() {
        GreenMail encrypted = new GreenMail(ServerSetupTest.SMTP.dynamicPort().setStartTlsEnabled(true));
        encrypted.setUser("linkpulse", "mail-server-password");
        encrypted.start();
        try {
            Map<String, String> settings = prodSettings();
            settings.put("MAIL_PORT", String.valueOf(encrypted.getSmtp().getPort()));

            // The test server's certificate is self-signed, like that of someone in the middle.
            inProd(settings, mailer -> assertThatThrownBy(() -> mailer.send(TO, "Hello", "Text"))
                    .hasStackTraceContaining("SSLHandshakeException"));
            assertThat(encrypted.getReceivedMessages()).isEmpty();

            settings.put("spring.mail.properties.mail.smtp.ssl.trust", "localhost");
            settings.put("spring.mail.properties.mail.smtp.ssl.checkserveridentity", "false");
            inProd(settings, mailer -> mailer.send(TO, "Hello", "Text"));
            assertThat(encrypted.getReceivedMessages()).hasSize(1);

            settings.put("MAIL_PASSWORD", "wrong");
            inProd(settings, mailer -> assertThatThrownBy(() -> mailer.send(TO, "Hello", "Text"))
                    .isInstanceOf(MailAuthenticationException.class));
        } finally {
            encrypted.stop();
        }
    }

    /** The app logs this error, and an email can contain a link that works like a password. */
    @Test
    void theErrorDoesNotShowWhatTheEmailSays() {
        inProd(prodSettings(), mailer -> assertThatThrownBy(() -> mailer.send(TO, "Hello", "/reset-password/s3cret"))
                .isInstanceOf(MailException.class)
                .satisfies(error -> assertThat(Throwables.getStackTrace(error)).doesNotContain("s3cret")));
    }

    /** By default the mail library waits forever, and so would the request that sends the email. */
    @Test
    void aServerThatDoesNotAnswerIsGivenUpOn() throws IOException {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            inDev(silent.getLocalPort(), mailer -> assertTimeoutPreemptively(Duration.ofSeconds(15), () ->
                    assertThatThrownBy(() -> mailer.send(TO, "Hello", "Text")).isInstanceOf(MailException.class)));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"MAIL_HOST", "MAIL_USERNAME", "MAIL_PASSWORD", "MAIL_FROM"})
    void prodDoesNotStartWithoutItsMailSettings(String variable) {
        Map<String, String> missing = prodSettings();
        missing.remove(variable);
        assertProdDoesNotStart(missing, variable);

        Map<String, String> empty = prodSettings();
        empty.put(variable, "");
        assertProdDoesNotStart(empty, variable);
    }

    /** Otherwise the app would start and then fail to send every email. */
    @Test
    void theSenderMustBeAnEmailAddress() {
        Map<String, String> settings = prodSettings();
        settings.put("MAIL_FROM", "Linkpulse");

        assertProdDoesNotStart(settings, "MAIL_FROM");
    }

    private Map<String, String> prodSettings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("MAIL_HOST", "localhost");
        settings.put("MAIL_PORT", String.valueOf(server.getSmtp().getPort()));
        settings.put("MAIL_USERNAME", "linkpulse");
        settings.put("MAIL_PASSWORD", "mail-server-password");
        settings.put("MAIL_FROM", "Linkpulse <no-reply@linkpulse.test>");
        return settings;
    }

    private void inDev(int port, Consumer<Mailer> action) {
        app.withPropertyValues("spring.profiles.active=dev", "MAIL_PORT=" + port)
                .run(context -> action.accept(context.getBean(Mailer.class)));
    }

    private void inProd(Map<String, String> settings, Consumer<Mailer> action) {
        prod(settings).run(context -> action.accept(context.getBean(Mailer.class)));
    }

    private void assertProdDoesNotStart(Map<String, String> settings, String variable) {
        prod(settings).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasStackTraceContaining(variable);
        });
    }

    private ApplicationContextRunner prod(Map<String, String> settings) {
        return app.withPropertyValues("spring.profiles.active=prod")
                .withPropertyValues(settings.entrySet().stream().map(Object::toString).toArray(String[]::new));
    }

    private MimeMessage onlyEmail() {
        assertThat(server.getReceivedMessages()).hasSize(1);
        return server.getReceivedMessages()[0];
    }

    private static String header(MimeMessage email, String name) {
        try {
            return email.getHeader(name, ",");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String subject(MimeMessage email) {
        try {
            return email.getSubject();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String text(MimeMessage email) {
        try {
            return ((String) email.getContent()).replace("\r\n", "\n").stripTrailing();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
