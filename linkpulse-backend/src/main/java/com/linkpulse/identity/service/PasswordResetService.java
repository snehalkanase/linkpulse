package com.linkpulse.identity.service;

import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.entity.UserToken.Purpose;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.config.AppProperties;
import com.linkpulse.shared.mail.Mailer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/** Lets someone who forgot their password choose a new one, with a link in an email (ADR-002). */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordResetService {

    /** Short, because whoever has the link can take over the account. */
    public static final Duration LIFETIME = Duration.ofMinutes(30);

    private final UserRepository userRepository;
    private final UserTokenService userTokenService;
    private final RefreshTokenService refreshTokenService;
    private final PasswordEncoder passwordEncoder;
    private final Mailer mailer;
    private final AppProperties appProperties;
    private final TransactionTemplate transaction;
    private final TaskExecutor backgroundTasks;

    /**
     * Returns before anything is looked up or sent. Otherwise the time it takes, or an error from the
     * mail server, would tell whether there is an account with this address.
     */
    public void requestLink(String email) {
        backgroundTasks.execute(() -> {
            try {
                sendLink(email.toLowerCase(Locale.ROOT));
            } catch (RuntimeException e) {
                log.error("Could not send a password reset email", e);
            }
        });
    }

    /** Replaces an earlier link. The email is sent after the token was saved, see {@link Mailer}. */
    private void sendLink(String email) {
        Optional<String> token = transaction.execute(status -> userRepository.findByEmail(email)
                .map(User::getId)
                .flatMap(userRepository::findAndLockById)
                .map(user -> userTokenService.issue(user, Purpose.RESET_PASSWORD, LIFETIME)));
        token.ifPresent(value -> mailer.send(email, "Choose a new password", """
                Someone asked for a new password for your Linkpulse account. If it was you, choose one here:

                %s/reset-password/%s

                The link works once, for %d minutes. If it wasn't you, you can ignore this email: your password stays the same.
                """.formatted(appProperties.baseUrl(), value, LIFETIME.toMinutes())));
    }

    /** Ends every session, because whoever knew the old password may be logged in somewhere. */
    @Transactional
    public void reset(String token, String newPassword) {
        User user = userTokenService.redeem(token, Purpose.RESET_PASSWORD);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setVerified(true); // They received the email.
        refreshTokenService.endAllSessions(user);
    }
}
