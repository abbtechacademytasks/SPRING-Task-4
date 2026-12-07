package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.repository.TokenBlacklistRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class TokenBlacklistServiceTests {

    private static final Long ACCOUNT_ID = 42L;
    private static final Long TOKEN_ID = 7L;
    private static final String JTI = "token-7";
    private static final String SESSION_ID = "session-1";

    private final TokenBlacklistRepository blacklist = mock(TokenBlacklistRepository.class);
    private final AuthTokenRepository tokens = mock(AuthTokenRepository.class);
    private final TokenBlacklistService service = new TokenBlacklistService(blacklist, tokens);

    @Test
    void cachesOnlyPositiveLookupsWithoutTransactionSynchronization() {
        when(blacklist.existsByJti(JTI)).thenReturn(false, true);

        assertThat(service.isBlacklisted(JTI)).isFalse();
        assertThat(service.isBlacklisted(JTI)).isTrue();
        assertThat(service.isBlacklisted(JTI)).isTrue();

        verify(blacklist, times(2)).existsByJti(JTI);
    }

    @Test
    void publishesRevocationToCacheAfterCommit() {
        AuthToken token = lockToken(TOKEN_ID, JTI, Instant.MAX);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.blacklist(token, RevokeReason.LOGOUT);
            assertThat(service.isBlacklisted(JTI)).isFalse();

            var callbacks = TransactionSynchronizationManager.getSynchronizations();
            assertThat(callbacks).hasSize(1);
            callbacks.forEach(TransactionSynchronization::afterCommit);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        assertThat(service.isBlacklisted(JTI)).isTrue();
        verify(blacklist).existsByJti(JTI);
    }

    @Test
    void rolledBackPositiveLookupDoesNotPopulateCache() {
        when(blacklist.existsByJti(JTI)).thenReturn(true, false);
        TransactionSynchronizationManager.initSynchronization();
        try {
            assertThat(service.isBlacklisted(JTI)).isTrue();

            var callbacks = TransactionSynchronizationManager.getSynchronizations();
            assertThat(callbacks).hasSize(1);
            callbacks.forEach(callback -> callback.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        assertThat(service.isBlacklisted(JTI)).isFalse();
        verify(blacklist, times(2)).existsByJti(JTI);
    }

    @Test
    void revokesSessionEvenWhenAnIdDisappearsAndTheBlacklistEntryAlreadyExists() {
        AuthToken token = lockToken(TOKEN_ID, JTI, Instant.MAX);
        when(tokens.findUnrevokedIdsBySessionId(SESSION_ID)).thenReturn(List.of(6L, TOKEN_ID));
        when(tokens.findByIdForUpdate(6L)).thenReturn(Optional.empty());
        when(blacklist.insertIfAbsent(eq(JTI), eq(ACCOUNT_ID), eq("REFRESH"), eq("LOGOUT"),
                eq(Instant.MAX), any(Instant.class))).thenReturn(0);

        service.revokeSession(SESSION_ID, RevokeReason.LOGOUT);

        verify(tokens).findByIdForUpdate(6L);
        assertRevoked(token, RevokeReason.LOGOUT);
        verify(blacklist).insertIfAbsent(JTI, ACCOUNT_ID, "REFRESH", "LOGOUT", Instant.MAX, token.getRevokedAt());
        assertThat(service.isBlacklisted(JTI)).isTrue();
        verifyNoMoreInteractions(blacklist);
    }

    @Test
    void revokesAllAccountTokensAndLeavesAlreadyRevokedRowAlone() {
        AuthToken fresh = lockToken(TOKEN_ID, JTI, Instant.MAX);
        AuthToken alreadyRevoked = lockToken(8L, "token-8", Instant.MAX);
        Instant oldRevocation = Instant.EPOCH;
        alreadyRevoked.setRevoked(true);
        alreadyRevoked.setRevokedAt(oldRevocation);
        alreadyRevoked.setRevokeReason(RevokeReason.LOGOUT);
        when(tokens.findUnrevokedIdsByAccountId(ACCOUNT_ID)).thenReturn(List.of(TOKEN_ID, 8L));
        when(blacklist.insertIfAbsent(eq(JTI), eq(ACCOUNT_ID), eq("REFRESH"), eq("ADMIN_REVOKE"),
                eq(Instant.MAX), any(Instant.class))).thenReturn(1);

        service.revokeAll(ACCOUNT_ID, RevokeReason.ADMIN_REVOKE);

        assertRevoked(fresh, RevokeReason.ADMIN_REVOKE);
        verify(blacklist).insertIfAbsent(JTI, ACCOUNT_ID, "REFRESH", "ADMIN_REVOKE", Instant.MAX, fresh.getRevokedAt());
        assertThat(alreadyRevoked.getRevokedAt()).isEqualTo(oldRevocation);
        assertThat(alreadyRevoked.getRevokeReason()).isEqualTo(RevokeReason.LOGOUT);
        verifyNoMoreInteractions(blacklist);
    }

    @Test
    void marksExpiredTokenRevokedWithoutAddingItToBlacklist() {
        AuthToken token = lockToken(TOKEN_ID, JTI, Instant.EPOCH);

        service.blacklist(token, RevokeReason.LOGOUT);

        assertRevoked(token, RevokeReason.LOGOUT);
        verifyNoInteractions(blacklist);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void skipsFetchingTokenRowsWhenRevocationScopeIsEmpty(boolean sessionScope) {
        if (sessionScope) {
            when(tokens.findUnrevokedIdsBySessionId(SESSION_ID)).thenReturn(List.of());
            service.revokeSession(SESSION_ID, RevokeReason.LOGOUT);
            verify(tokens).findUnrevokedIdsBySessionId(SESSION_ID);
        } else {
            when(tokens.findUnrevokedIdsByAccountId(ACCOUNT_ID)).thenReturn(List.of());
            service.revokeAll(ACCOUNT_ID, RevokeReason.LOGOUT_ALL);
            verify(tokens).findUnrevokedIdsByAccountId(ACCOUNT_ID);
        }
        verifyNoMoreInteractions(tokens);
        verifyNoInteractions(blacklist);
    }

    private AuthToken lockToken(Long id, String jti, Instant expiresAt) {
        var account = new Account();
        account.setId(ACCOUNT_ID);
        var token = new AuthToken();
        token.setId(id);
        token.setJti(jti);
        token.setAccount(account);
        token.setTokenType(TokenType.REFRESH);
        token.setExpiresAt(expiresAt);
        when(tokens.findByIdForUpdate(id)).thenReturn(Optional.of(token));
        return token;
    }

    private static void assertRevoked(AuthToken token, RevokeReason reason) {
        assertThat(token.isRevoked()).isTrue();
        assertThat(token.getRevokedAt()).isNotNull();
        assertThat(token.getRevokeReason()).isEqualTo(reason);
    }
}
