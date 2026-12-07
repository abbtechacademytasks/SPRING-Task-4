package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.repository.TokenBlacklistRepository;
import org.springframework.transaction.annotation.Transactional;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;

@Slf4j
@Service
@RequiredArgsConstructor
public class TokenBlacklistService {

    private final TokenBlacklistRepository tokenBlacklistRepository;
    private final AuthTokenRepository authTokenRepository;

    private final Cache<String, Boolean> revokedTokens = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(1))
            .maximumSize(10_000)
            .build();

    public boolean isBlacklisted(String jti) {
        if (Boolean.TRUE.equals(revokedTokens.getIfPresent(jti))) {
            return true;
        }
        if (!tokenBlacklistRepository.existsByJti(jti)) {
            return false;
        }
        cacheAfterCommit(jti);
        return true;
    }

    private void cacheAfterCommit(String jti) {
        // A rollback must not leave a token incorrectly blacklisted in memory.
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    revokedTokens.put(jti, true);
                }
            });
        } else {
            revokedTokens.put(jti, true);
        }
    }

    @Transactional
    public void blacklist(AuthToken token, RevokeReason reason) {
        blacklistById(token.getId(), reason);
    }

    @Transactional
    public void revokeSession(String sessionId, RevokeReason reason) {
        for (Long id : authTokenRepository.findUnrevokedIdsBySessionId(sessionId)) {
            blacklistById(id, reason);
        }
    }

    @Transactional
    public void revokeAll(Long accountId, RevokeReason reason) {
        for (Long id : authTokenRepository.findUnrevokedIdsByAccountId(accountId)) {
            blacklistById(id, reason);
        }
    }

    private void blacklistById(Long tokenId, RevokeReason reason) {
        AuthToken stored = authTokenRepository.findByIdForUpdate(tokenId).orElse(null);
        if (stored == null) {
            // The cleanup job may have deleted an expired row since we collected its ID.
            return;
        }

        if (stored.isRevoked()) {
            return;
        }

        Instant now = Instant.now();

        stored.setRevoked(true);
        stored.setRevokedAt(now);
        stored.setRevokeReason(reason);

        if (!stored.getExpiresAt().isAfter(now)) {
            return;
        }

        // ON CONFLICT keeps the transaction usable if the jti already exists.
        int inserted = tokenBlacklistRepository.insertIfAbsent(stored.getJti(), stored.getAccount().getId(),
                stored.getTokenType().name(), reason.name(), stored.getExpiresAt(), now);
        if (inserted == 0) {
            log.debug("Revocation already recorded");
        }
        cacheAfterCommit(stored.getJti());
    }
}
