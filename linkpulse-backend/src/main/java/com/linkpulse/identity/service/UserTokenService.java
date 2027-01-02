package com.linkpulse.identity.service;

import com.linkpulse.identity.entity.User;
import com.linkpulse.identity.entity.UserToken;
import com.linkpulse.identity.entity.UserToken.Purpose;
import com.linkpulse.identity.repository.UserRepository;
import com.linkpulse.identity.repository.UserTokenRepository;
import com.linkpulse.shared.exception.BadRequestException;
import com.linkpulse.shared.exception.GoneException;
import com.linkpulse.shared.security.SecretToken;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/**
 * Tokens for the links in emails to a user (ADR-002). Whoever has one reads that user's email.
 * Every method needs the user to be locked, so that a token can't be used while it is being replaced.
 */
@Service
@RequiredArgsConstructor
public class UserTokenService {

    private final UserTokenRepository userTokenRepository;
    private final UserRepository userRepository;

    /**
     * Replaces the user's earlier token for the same purpose.
     *
     * @param user locked by the caller, see {@link UserRepository#findAndLockById}
     * @return the token itself; this is the only moment it is known, because only its hash is stored
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String issue(User user, Purpose purpose, Duration lifetime) {
        revoke(user, purpose);
        String token = SecretToken.generate();
        UserToken stored = new UserToken();
        stored.setUser(user);
        stored.setPurpose(purpose);
        stored.setTokenHash(SecretToken.hash(token));
        stored.setExpiresAt(Instant.now().plus(lifetime));
        userTokenRepository.save(stored);
        return token;
    }

    /** @param user locked by the caller */
    @Transactional(propagation = Propagation.MANDATORY)
    public void revoke(User user, Purpose purpose) {
        userTokenRepository.deleteByUserIdAndPurpose(user.getId(), purpose);
    }

    /** @return the user it was sent to, locked until the transaction ends */
    @Transactional(propagation = Propagation.MANDATORY)
    public User redeem(String token, Purpose purpose) {
        String hash = SecretToken.hash(token);
        UserToken stored = userTokenRepository.findUserId(hash, purpose)
                .flatMap(userRepository::findAndLockById)
                .flatMap(user -> userTokenRepository.findByTokenHash(hash))
                .orElseThrow(() -> new BadRequestException(
                        "This link is not valid. It may have been replaced by a newer one."));
        if (stored.getUsedAt() != null) {
            throw new GoneException("This link was already used.");
        }
        if (!Instant.now().isBefore(stored.getExpiresAt())) {
            throw new GoneException("This link has expired. Ask for a new one.");
        }
        stored.setUsedAt(Instant.now());
        return stored.getUser();
    }
}
