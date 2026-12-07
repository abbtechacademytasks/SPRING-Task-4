package az.iktex.organization.structure.testders;

import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.repository.TokenBlacklistRepository;
import az.iktex.organization.structure.testders.request.RegisterRequest;
import az.iktex.organization.structure.testders.service.AccountRegistrationService;
import az.iktex.organization.structure.testders.service.TokenBlacklistService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class TokenBlacklistIntegrationTests {

    @Autowired private AccountRegistrationService registrationService;
    @Autowired private AccountRepository accounts;
    @Autowired private AuthTokenRepository tokens;
    @Autowired private TokenBlacklistRepository blacklist;
    @Autowired private TokenBlacklistService service;
    @Autowired private EntityManager entityManager;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    @Test
    void recordsRevocationAndKeepsItsOriginalReasonOnRetry() {
        AuthToken token = issueToken(Instant.now().plusSeconds(900));
        assertThat(service.isBlacklisted(token.getJti())).isFalse();

        service.blacklist(token, RevokeReason.LOGOUT);
        flushAndClear();

        var revoked = tokens.findByJti(token.getJti()).orElseThrow();
        var entry = blacklist.findByJti(token.getJti()).orElseThrow();
        Instant originalRevokedAt = revoked.getRevokedAt();
        assertThat(revoked.isRevoked()).isTrue();
        assertThat(originalRevokedAt).isNotNull();
        assertThat(revoked.getRevokeReason()).isEqualTo(RevokeReason.LOGOUT);
        assertThat(entry.getAccountId()).isEqualTo(revoked.getAccount().getId());
        assertThat(entry.getTokenType()).isEqualTo(TokenType.ACCESS);
        assertThat(entry.getReason()).isEqualTo(RevokeReason.LOGOUT);
        assertThat(entry.getExpiresAt()).isEqualTo(revoked.getExpiresAt());
        assertThat(service.isBlacklisted(token.getJti())).isTrue();

        service.blacklist(token, RevokeReason.ADMIN_REVOKE);
        flushAndClear();

        var afterRetry = tokens.findByJti(token.getJti()).orElseThrow();
        assertThat(afterRetry.getRevokedAt()).isEqualTo(originalRevokedAt);
        assertThat(afterRetry.getRevokeReason()).isEqualTo(RevokeReason.LOGOUT);
        assertThat(blacklist.countByAccountId(entry.getAccountId())).isEqualTo(1);
    }

    @Test
    void revokesExpiredTokenWithoutAddingItToBlacklist() {
        AuthToken token = issueToken(Instant.now().minusSeconds(60));

        service.blacklist(token, RevokeReason.LOGOUT);
        flushAndClear();

        var revoked = tokens.findByJti(token.getJti()).orElseThrow();
        assertThat(revoked.isRevoked()).isTrue();
        assertThat(revoked.getRevokeReason()).isEqualTo(RevokeReason.LOGOUT);
        assertThat(service.isBlacklisted(token.getJti())).isFalse();
    }

    @Test
    void concurrentRevocationsCommitWithoutOverwritingTheFirstReason() throws Exception {
        var transactions = new TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        AuthToken token = transactions.execute(status -> issueToken(Instant.now().plusSeconds(900)));
        long accountId = token.getAccount().getId();
        var firstHasWritten = new CountDownLatch(1);
        var secondIsStarting = new CountDownLatch(1);
        var allowFirstCommit = new CountDownLatch(1);
        var secondBackend = new AtomicInteger();

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> transactions.executeWithoutResult(status -> {
                service.blacklist(token, RevokeReason.LOGOUT);
                firstHasWritten.countDown();
                await(allowFirstCommit);
            }));
            try {
                await(firstHasWritten);
                var second = executor.submit(() -> transactions.executeWithoutResult(status -> {
                    secondBackend.set(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                    secondIsStarting.countDown();
                    service.blacklist(token, RevokeReason.ADMIN_REVOKE);
                }));
                await(secondIsStarting);
                awaitPostgresLock(secondBackend.get());
                allowFirstCommit.countDown();
                first.get(10, TimeUnit.SECONDS);
                second.get(10, TimeUnit.SECONDS);
            } finally {
                allowFirstCommit.countDown();
            }

            transactions.executeWithoutResult(status -> {
                assertThat(blacklist.countByAccountId(accountId)).isEqualTo(1);
                assertThat(blacklist.findByJti(token.getJti()).orElseThrow().getReason())
                        .isEqualTo(RevokeReason.LOGOUT);
                var stored = tokens.findByJti(token.getJti()).orElseThrow();
                assertThat(stored.isRevoked()).isTrue();
                assertThat(stored.getRevokeReason()).isEqualTo(RevokeReason.LOGOUT);
            });
        } finally {
            transactions.executeWithoutResult(status -> {
                blacklist.findByJti(token.getJti()).ifPresent(blacklist::delete);
                tokens.findByJti(token.getJti()).ifPresent(tokens::delete);
                entityManager.flush();
                accounts.deleteById(accountId);
            });
        }
    }

    private void awaitPostgresLock(int backendPid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            Integer blockers = jdbc.queryForObject(
                    "select cardinality(pg_blocking_pids(?))", Integer.class, backendPid);
            if (blockers != null && blockers > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Second revocation did not wait for the PostgreSQL row lock");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for concurrent revocation");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Revocation test interrupted", exception);
        }
    }

    private AuthToken issueToken(Instant expiresAt) {
        String username = "rev_" + UUID.randomUUID().toString().replace("-", "");
        long accountId = registrationService.register(
                new RegisterRequest(username, username + "@example.test", "ExamplePassword42")).id();
        var token = new AuthToken();
        token.setJti(UUID.randomUUID().toString());
        token.setSessionId(UUID.randomUUID().toString());
        token.setTokenType(TokenType.ACCESS);
        token.setAccount(accounts.getReferenceById(accountId));
        token.setIssuedAt(expiresAt.minusSeconds(900));
        token.setExpiresAt(expiresAt);
        return tokens.saveAndFlush(token);
    }

    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }
}
