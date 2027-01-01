package com.linkpulse.identity.service;

import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.entity.UserToken.Purpose;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.shared.exception.ConflictException;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.shared.mail.Mailer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;

/** Finds out whether a new account's email address belongs to whoever signed up with it (ADR-002). */
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    public static final Duration LIFETIME = Duration.ofHours(24);

    private final UserRepository userRepository;
    private final UserTokenService userTokenService;
    private final Mailer mailer;
    private final AppProperties appProperties;
    private final TransactionTemplate transaction;

    /**
     * Sends a link that replaces the one before. The email contains nothing the user typed, because
     * anyone can sign up with someone else's address.
     *
     * <p>Not @Transactional: the email is sent after the token was saved, see {@link Mailer}.
     */
    public void sendLink(UUID userId) {
        Link link = transaction.execute(status -> createLink(userId));
        mailer.send(link.email(), "Confirm your email address", """
                Someone signed up for Linkpulse with this email address. If it was you, confirm the address:

                %s/verify-email/%s

                The link works once, for %d hours. If it wasn't you, you can ignore this email.
                """.formatted(appProperties.baseUrl(), link.token(), LIFETIME.toHours()));
    }

    private Link createLink(UUID userId) {
        User user = userRepository.findAndLockById(userId)
                .orElseThrow(() -> new UnauthorizedException("This account no longer exists."));
        if (user.isVerified()) {
            throw new ConflictException("Your email address is already confirmed.");
        }
        return new Link(user.getEmail(), userTokenService.issue(user, Purpose.VERIFY_EMAIL, LIFETIME));
    }

    /** Needs no login: people often read their email on another device. */
    @Transactional
    public void verify(String token) {
        userTokenService.redeem(token, Purpose.VERIFY_EMAIL).setVerified(true);
    }

    private record Link(String email, String token) {
    }
}
