package com.linkpulse.identity.service;

import com.linkpulse.identity.entity.RefreshToken;
import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.repository.RefreshTokenRepository;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.shared.exception.UnauthorizedException;
import com.linkpulse.shared.security.SecretToken;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Refresh tokens (ADR-002): random values that mean nothing by themselves, looked up by their hash. */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    public static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(30);


    private final RefreshTokenRepository refreshTokenRepository;
    private final UserRepository userRepository;

    /** @return the token itself; this is the only moment it is known, because only its hash is stored */
    @Transactional
    public String issue(User user, UUID familyId, String userAgent) {
        String token = SecretToken.generate();
        store(token, user, familyId, userAgent);
        return token;
    }

    /**
     * Finds the token a client presents. If it was already replaced or revoked, either the client
     * or someone else has a stolen copy, so the whole session ends.
     *
     * <p>The caller's transaction must not roll back on the UnauthorizedException, or the session
     * would stay alive.
     */
    @Transactional(propagation = Propagation.MANDATORY, noRollbackFor = UnauthorizedException.class)
    public RefreshToken verify(String token) {
        RefreshToken stored = findAndLockUser(token).orElseThrow(RefreshTokenService::sessionEnded);

        Instant now = Instant.now();
        if (stored.getRevokedAt() != null) {
            log.warn("Refresh token reused; ending session {} of user {}",
                    stored.getFamilyId(), stored.getUser().getId());
            refreshTokenRepository.revokeFamily(stored.getFamilyId(), now);
            throw sessionEnded();
        }
        if (!now.isBefore(stored.getExpiresAt())) {
            throw sessionEnded();
        }
        return stored;
    }

    /** @return the token that takes the place of a verified one; it lasts another 30 days */
    @Transactional(propagation = Propagation.MANDATORY)
    public String replace(RefreshToken old, String userAgent) {
        String token = SecretToken.generate();
        RefreshToken replacement = store(token, old.getUser(), old.getFamilyId(), userAgent);
        old.setRevokedAt(Instant.now());
        old.setReplacedBy(replacement.getId());
        return token;
    }

    /** Logout: ends the session this token belongs to, if there is one. */
    @Transactional
    public void endSession(String token) {
        findAndLockUser(token)
                .ifPresent(stored -> refreshTokenRepository.revokeFamily(stored.getFamilyId(), Instant.now()));
    }

    /**
     * Logs the user out everywhere.
     *
     * @param user locked by the caller, so that no session can be started or continued in the meantime
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endAllSessions(User user) {
        refreshTokenRepository.revokeAllOfUser(user.getId(), Instant.now());
    }

    /**
     * Logs the user out everywhere else.
     *
     * @param user      locked by the caller, as for {@link #endAllSessions}
     * @param sessionId the one that stays, from the access token's {@code sid}
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void endOtherSessions(User user, UUID sessionId) {
        refreshTokenRepository.revokeOtherFamilies(user.getId(), sessionId, Instant.now());
    }

    /**
     * Refreshes and logouts of one user happen one after the other. Otherwise a token created while
     * its session is being ended could escape. The token is read after the lock, to see its latest state.
     */
    private Optional<RefreshToken> findAndLockUser(String token) {
        String hash = SecretToken.hash(token);
        return refreshTokenRepository.findUserIdByTokenHash(hash)
                .flatMap(userRepository::findAndLockById)
                .flatMap(user -> refreshTokenRepository.findByTokenHash(hash));
    }

    /** The same answer in every case, so that it tells a thief nothing. */
    private static UnauthorizedException sessionEnded() {
        return new UnauthorizedException("Your session has ended. Please log in again.");
    }

    private RefreshToken store(String token, User user, UUID familyId, String userAgent) {
        RefreshToken stored = new RefreshToken();
        stored.setUser(user);
        stored.setFamilyId(familyId);
        stored.setTokenHash(SecretToken.hash(token));
        stored.setExpiresAt(Instant.now().plus(REFRESH_TOKEN_LIFETIME));
        stored.setUserAgent(userAgent);
        return refreshTokenRepository.save(stored);
    }
}
