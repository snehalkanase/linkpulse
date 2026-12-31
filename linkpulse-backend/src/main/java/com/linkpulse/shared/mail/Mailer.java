package com.linkpulse.shared.mail;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSender;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.stereotype.Component;

/**
 * Sends the app's emails. The mail server comes from the {@code spring.mail.*} properties: Mailpit
 * in development, the email provider in production.
 */
@Component
public class Mailer {

    private final MailSender mailSender;
    private final String from;

    /** Stops startup when a setting is missing; otherwise every email would fail later. */
    public Mailer(MailSender mailSender, MailProperties server, @Value("${app.mail-from}") String from) {
        requireSet("MAIL_HOST", server.getHost());
        if (server.getUsername() != null) { // Mailpit needs no login.
            requireSet("MAIL_USERNAME", server.getUsername());
            requireSet("MAIL_PASSWORD", server.getPassword());
        }
        requireAddress(from);
        this.mailSender = mailSender;
        this.from = from;
    }

    /**
     * Waits until the mail server has accepted the email, so call it outside database transactions.
     *
     * @throws MailException if the email can't be sent; the API answers with a 503
     */
    public void send(String to, String subject, String text) {
        SimpleMailMessage email = new SimpleMailMessage();
        email.setFrom(from);
        email.setTo(to);
        email.setSubject(subject);
        email.setText(text);
        mailSender.send(email);
    }

    /** Spring leaves "${MAIL_HOST}" as it is when that variable doesn't exist. */
    private static void requireSet(String variable, String value) {
        if (value == null || value.isBlank() || value.equals("${" + variable + "}")) {
            throw new IllegalStateException(variable + " must be set");
        }
    }

    private static void requireAddress(String from) {
        requireSet("MAIL_FROM", from);
        try {
            new InternetAddress(from).validate();
        } catch (AddressException e) {
            throw new IllegalStateException(
                    "MAIL_FROM must be an email address, such as Linkpulse <no-reply@example.com>, got: " + from, e);
        }
    }
}
