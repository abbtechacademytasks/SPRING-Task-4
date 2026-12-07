package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.exception.BaseException;
import az.iktex.organization.structure.testders.exception.ForbiddenException;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.exception.RefreshReuseException;
import az.iktex.organization.structure.testders.exception.UnauthorizedException;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.request.ChangePasswordRequest;
import az.iktex.organization.structure.testders.request.LoginRequest;
import az.iktex.organization.structure.testders.response.AccountResponse;
import az.iktex.organization.structure.testders.response.AuthResponse;
import az.iktex.organization.structure.testders.response.SessionResponse;
import az.iktex.organization.structure.testders.security.AuthPrincipal;
import az.iktex.organization.structure.testders.security.jwt.JwtService;
import io.jsonwebtoken.Claims;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class AuthServiceTests {

    private static final Long ACCOUNT_ID = 42L;
    private static final String USERNAME = "ana";
    private static final String JTI = "refresh-id";
    private static final String SESSION_ID = "session-1";
    private static final String OTHER_SESSION_ID = "session-2";
    private static final String REFRESH_VALUE = "refresh-value";
    private static final String ENCODED_PASSWORD = "encoded-password";
    private static final Instant LOGIN_AT = Instant.parse("2026-12-01T12:00:00Z");
    private static final Duration LOCKOUT = Duration.ofMinutes(15);
    private static final LoginRequest LOGIN = new LoginRequest("ana@example.test", "example-password");
    private static final AuthPrincipal PRINCIPAL = new AuthPrincipal(ACCOUNT_ID, USERNAME, Role.USER,
            "access-id", SESSION_ID);
    private static final AuthResponse PAIR = new AuthResponse("Bearer", "access-value", 300, REFRESH_VALUE, 3600);

    private final AuthenticationManager authentication = mock(AuthenticationManager.class);
    private final AccountRepository accounts = mock(AccountRepository.class);
    private final AuthTokenRepository tokens = mock(AuthTokenRepository.class);
    private final TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
    private final TokenService tokenService = mock(TokenService.class);
    private final JwtService jwt = mock(JwtService.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final AuthService service = new AuthService(authentication, accounts, tokens, blacklist, tokenService,
            jwt, encoder);
    private final Account account = new Account();

    @BeforeEach
    void prepareAccount() {
        account.setId(ACCOUNT_ID);
        account.setUsername(USERNAME);
        account.setEmail(LOGIN.login());
        account.setPassword(ENCODED_PASSWORD);
        account.setRole(Role.USER);
        account.setCreatedAt(LOGIN_AT);
    }

    @Test
    void successfulLoginClearsExpiredLockAndIssuesTokensForNewSession() {
        account.setFailedLoginAttempts(5);
        account.setLockedUntil(Instant.EPOCH);
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.of(account));
        when(authentication.authenticate(any())).thenAnswer(invocation -> {
            assertThat(account.getFailedLoginAttempts()).isZero();
            assertThat(account.getLockedUntil()).isNull();
            return new UsernamePasswordAuthenticationToken(USERNAME, null, List.of());
        });
        when(accounts.findByUsername(USERNAME)).thenReturn(Optional.of(account));
        when(tokenService.issuePair(eq(account), anyString())).thenReturn(PAIR);

        assertThat(service.login(LOGIN)).isSameAs(PAIR);

        var credentials = ArgumentCaptor.forClass(UsernamePasswordAuthenticationToken.class);
        var sessionId = ArgumentCaptor.forClass(String.class);
        var order = inOrder(accounts, authentication, tokenService);
        order.verify(accounts).findByLoginForUpdate(LOGIN.login());
        order.verify(authentication).authenticate(credentials.capture());
        order.verify(accounts).findByUsername(USERNAME);
        order.verify(tokenService).issuePair(eq(account), sessionId.capture());
        assertThat(credentials.getValue().isAuthenticated()).isFalse();
        assertThat(credentials.getValue().getPrincipal()).isEqualTo(LOGIN.login());
        assertThat(credentials.getValue().getCredentials()).isEqualTo(LOGIN.password());
        assertThat(UUID.fromString(sessionId.getValue()).toString()).isEqualTo(sessionId.getValue());
    }

    @Test
    void rejectsTemporarilyLockedAccountBeforeAuthenticating() {
        account.setFailedLoginAttempts(5);
        account.setLockedUntil(Instant.MAX);
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.of(account));

        assertThatThrownBy(() -> service.login(LOGIN)).isInstanceOf(LockedException.class);

        assertThat(account.getFailedLoginAttempts()).isEqualTo(5);
        assertThat(account.getLockedUntil()).isEqualTo(Instant.MAX);
        verifyNoInteractions(authentication, tokenService);
    }

    @Test
    void incrementsFailedAttemptsBeforeLockoutThreshold() {
        account.setFailedLoginAttempts(3);
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.of(account));
        BadCredentialsException failure = rejectCredentials();

        assertThatThrownBy(() -> service.login(LOGIN)).isSameAs(failure);

        assertThat(account.getFailedLoginAttempts()).isEqualTo(4);
        assertThat(account.getLockedUntil()).isNull();
        verifyNoInteractions(tokenService);
    }

    @Test
    void locksAccountOnFifthFailureForFifteenMinutes() {
        account.setFailedLoginAttempts(4);
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.of(account));
        rejectCredentials();

        Instant before = Instant.now();
        assertThatThrownBy(() -> service.login(LOGIN)).isInstanceOf(LockedException.class);
        Instant after = Instant.now();

        assertThat(account.getFailedLoginAttempts()).isEqualTo(5);
        assertThat(account.getLockedUntil()).isBetween(before.plus(LOCKOUT), after.plus(LOCKOUT));
        verifyNoInteractions(tokenService);
    }

    @Test
    void disabledAccountDoesNotAccumulateFailuresOrClearItsLock() {
        account.setEnabled(false);
        account.setFailedLoginAttempts(2);
        account.setLockedUntil(Instant.EPOCH);
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.of(account));
        BadCredentialsException failure = rejectCredentials();

        assertThatThrownBy(() -> service.login(LOGIN)).isSameAs(failure);

        assertThat(account.getFailedLoginAttempts()).isEqualTo(2);
        assertThat(account.getLockedUntil()).isEqualTo(Instant.EPOCH);
        verifyNoInteractions(tokenService);
    }

    @Test
    void unknownLoginPropagatesBadCredentials() {
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.empty());
        BadCredentialsException failure = rejectCredentials();

        assertThatThrownBy(() -> service.login(LOGIN)).isSameAs(failure);

        verifyNoInteractions(tokenService);
    }

    @Test
    void authenticatedNameWithoutAccountCannotReceiveTokens() {
        when(accounts.findByLoginForUpdate(LOGIN.login())).thenReturn(Optional.empty());
        when(authentication.authenticate(any()))
                .thenReturn(new UsernamePasswordAuthenticationToken(USERNAME, null, List.of()));
        when(accounts.findByUsername(USERNAME)).thenReturn(Optional.empty());

        assertError(() -> service.login(LOGIN), UnauthorizedException.class, ErrorCode.AUTH_BAD_CREDENTIALS);

        verifyNoInteractions(tokenService);
    }

    @Test
    void refreshRejectsNonRefreshClaimsBeforeLoadingAccount() {
        claims(TokenType.ACCESS);

        assertError(() -> service.refresh(REFRESH_VALUE), UnauthorizedException.class,
                ErrorCode.AUTH_TOKEN_TYPE_MISMATCH);

        verifyNoInteractions(accounts, tokens, blacklist, tokenService);
    }

    @Test
    void refreshRejectsClaimsForMissingAccount() {
        claims(TokenType.REFRESH);
        when(accounts.findByLoginForUpdate(USERNAME)).thenReturn(Optional.empty());

        assertError(() -> service.refresh(REFRESH_VALUE), UnauthorizedException.class, ErrorCode.AUTH_TOKEN_INVALID);

        verifyNoInteractions(tokens, blacklist, tokenService);
    }

    @ParameterizedTest
    @EnumSource(InvalidRefreshRow.class)
    void refreshRejectsAbsentOrMismatchedTokenRows(InvalidRefreshRow invalidRow) {
        AuthToken token = refreshRow();
        switch (invalidRow) {
            case MISSING -> when(tokens.findByJti(JTI)).thenReturn(Optional.empty());
            case DIFFERENT_ACCOUNT -> {
                var otherAccount = new Account();
                otherAccount.setId(43L);
                token.setAccount(otherAccount);
            }
            case ACCESS_TOKEN -> token.setTokenType(TokenType.ACCESS);
            case DIFFERENT_SESSION -> token.setSessionId(OTHER_SESSION_ID);
        }

        assertError(() -> service.refresh(REFRESH_VALUE), UnauthorizedException.class, ErrorCode.AUTH_TOKEN_INVALID);

        verifyNoInteractions(blacklist, tokenService);
    }

    @Test
    void refreshReuseRevokesAllAccountTokens() {
        AuthToken token = refreshRow();
        token.setRevoked(true);
        token.setRevokeReason(RevokeReason.REFRESH_ROTATION);

        assertError(() -> service.refresh(REFRESH_VALUE), RefreshReuseException.class, ErrorCode.AUTH_REFRESH_REUSED);

        verify(blacklist).revokeAll(ACCOUNT_ID, RevokeReason.REFRESH_REUSE_DETECTED);
        verifyNoInteractions(tokenService);
    }

    @Test
    void blacklistedRefreshTokenIsRejectedWithoutRevokingOtherSessions() {
        refreshRow();
        when(blacklist.isBlacklisted(JTI)).thenReturn(true);

        assertError(() -> service.refresh(REFRESH_VALUE), UnauthorizedException.class, ErrorCode.AUTH_TOKEN_REVOKED);

        verify(blacklist).isBlacklisted(JTI);
        verifyNoMoreInteractions(blacklist);
        verifyNoInteractions(tokenService);
    }

    @Test
    void disabledAccountCannotRefresh() {
        refreshRow();
        account.setEnabled(false);

        assertError(() -> service.refresh(REFRESH_VALUE), ForbiddenException.class, ErrorCode.AUTH_ACCOUNT_DISABLED);

        verifyNoInteractions(tokenService);
    }

    @Test
    void expiredStoredRefreshTokenCannotRotateSession() {
        refreshRow().setExpiresAt(Instant.EPOCH);

        assertError(() -> service.refresh(REFRESH_VALUE), UnauthorizedException.class, ErrorCode.AUTH_TOKEN_EXPIRED);

        verifyNoInteractions(tokenService);
    }

    @Test
    void refreshRevokesPreviousPairBeforeIssuingNewPairWithOriginalLoginTime() {
        refreshRow();
        when(tokenService.issuePair(account, SESSION_ID, LOGIN_AT)).thenReturn(PAIR);

        assertThat(service.refresh(REFRESH_VALUE)).isSameAs(PAIR);

        var order = inOrder(accounts, tokens, blacklist, tokenService);
        order.verify(accounts).findByLoginForUpdate(USERNAME);
        order.verify(tokens).findByJti(JTI);
        order.verify(blacklist).isBlacklisted(JTI);
        order.verify(blacklist).revokeSession(SESSION_ID, RevokeReason.REFRESH_ROTATION);
        order.verify(tokenService).issuePair(account, SESSION_ID, LOGIN_AT);
    }

    @Test
    void logoutRevokesOnlyCurrentSessionAfterAccountLock() {
        lockAccount();

        service.logout(PRINCIPAL);

        var order = inOrder(accounts, blacklist);
        order.verify(accounts).findByIdForUpdate(ACCOUNT_ID);
        order.verify(blacklist).revokeSession(SESSION_ID, RevokeReason.LOGOUT);
        order.verifyNoMoreInteractions();
    }

    @Test
    void logoutAllRevokesAccountTokens() {
        lockAccount();

        service.logoutAll(PRINCIPAL);

        verify(blacklist).revokeAll(ACCOUNT_ID, RevokeReason.LOGOUT_ALL);
    }

    @Test
    void logoutRejectsMissingAccountBeforeRevocation() {
        when(accounts.findByIdForUpdate(ACCOUNT_ID)).thenReturn(Optional.empty());

        assertError(() -> service.logout(PRINCIPAL), InvalidRequestException.class, ErrorCode.ACCOUNT_NOT_FOUND);

        verifyNoInteractions(blacklist);
    }

    @Test
    void returnsOwnAccountDetails() {
        when(accounts.findById(ACCOUNT_ID)).thenReturn(Optional.of(account));

        assertThat(service.me(PRINCIPAL))
                .isEqualTo(new AccountResponse(ACCOUNT_ID, USERNAME, LOGIN.login(), Role.USER, true, LOGIN_AT));
    }

    @Test
    void readingMissingAccountReturnsAccountNotFound() {
        when(accounts.findById(ACCOUNT_ID)).thenReturn(Optional.empty());

        assertError(() -> service.me(PRINCIPAL), InvalidRequestException.class, ErrorCode.ACCOUNT_NOT_FOUND);
    }

    @Test
    void listsActiveSessionsAndIdentifiesCurrentSession() {
        activeSessions(token(SESSION_ID), token(OTHER_SESSION_ID));

        assertThat(service.sessions(PRINCIPAL)).containsExactly(
                new SessionResponse(SESSION_ID, LOGIN_AT, Instant.MAX, true),
                new SessionResponse(OTHER_SESSION_ID, LOGIN_AT, Instant.MAX, false));
    }

    @Test
    void revokesAnOwnedSession() {
        lockAccount();
        activeSessions(token(SESSION_ID), token(OTHER_SESSION_ID));

        service.revokeSession(PRINCIPAL, OTHER_SESSION_ID);

        var order = inOrder(accounts, tokens, blacklist);
        order.verify(accounts).findByIdForUpdate(ACCOUNT_ID);
        order.verify(tokens).findActive(eq(ACCOUNT_ID), eq(TokenType.REFRESH), any(Instant.class));
        order.verify(blacklist).revokeSession(OTHER_SESSION_ID, RevokeReason.SESSION_REVOKED);
    }

    @Test
    void rejectsRevocationWhenSessionIsAbsentFromAccountResults() {
        lockAccount();
        activeSessions(token(SESSION_ID));

        assertError(() -> service.revokeSession(PRINCIPAL, OTHER_SESSION_ID),
                InvalidRequestException.class, ErrorCode.SESSION_NOT_FOUND);

        verifyNoInteractions(blacklist);
    }

    @Test
    void rejectsWrongOldPasswordWithoutChangingHashOrRevokingTokens() {
        lockAccount();
        var change = new ChangePasswordRequest("wrong-password", "new-password");
        when(encoder.matches(change.oldPassword(), ENCODED_PASSWORD)).thenReturn(false);

        assertError(() -> service.changePassword(PRINCIPAL, change), InvalidRequestException.class,
                ErrorCode.AUTH_OLD_PASSWORD_WRONG);

        assertThat(account.getPassword()).isEqualTo(ENCODED_PASSWORD);
        assertThat(account.getPasswordChangedAt()).isNull();
        verifyNoInteractions(blacklist);
    }

    @Test
    void rejectsSamePasswordWithoutChangingHashOrRevokingTokens() {
        lockAccount();
        var change = new ChangePasswordRequest("current-password", "current-password");
        when(encoder.matches(change.oldPassword(), ENCODED_PASSWORD)).thenReturn(true);

        assertError(() -> service.changePassword(PRINCIPAL, change), InvalidRequestException.class,
                ErrorCode.AUTH_PASSWORD_SAME);

        assertThat(account.getPassword()).isEqualTo(ENCODED_PASSWORD);
        assertThat(account.getPasswordChangedAt()).isNull();
        verifyNoInteractions(blacklist);
    }

    @Test
    void changesPasswordHashAndRevokesExistingTokens() {
        lockAccount();
        var change = new ChangePasswordRequest("current-password", "new-password");
        when(encoder.matches(change.oldPassword(), ENCODED_PASSWORD)).thenReturn(true);
        when(encoder.encode(change.newPassword())).thenReturn("new-password-hash");

        Instant before = Instant.now();
        service.changePassword(PRINCIPAL, change);
        Instant after = Instant.now();

        assertThat(account.getPassword()).isEqualTo("new-password-hash");
        assertThat(account.getPasswordChangedAt()).isBetween(before, after);
        verify(blacklist).revokeAll(ACCOUNT_ID, RevokeReason.PASSWORD_CHANGED);
    }

    private BadCredentialsException rejectCredentials() {
        var error = new BadCredentialsException("Bad credentials");
        when(authentication.authenticate(any())).thenThrow(error);
        return error;
    }

    private Claims claims(TokenType type) {
        Claims claims = mock(Claims.class);
        when(jwt.parse(REFRESH_VALUE)).thenReturn(claims);
        when(claims.get("type", String.class)).thenReturn(type.name());
        when(claims.getSubject()).thenReturn(USERNAME);
        return claims;
    }

    private AuthToken refreshRow() {
        Claims claims = claims(TokenType.REFRESH);
        when(claims.get("sid", String.class)).thenReturn(SESSION_ID);
        when(claims.getId()).thenReturn(JTI);
        when(accounts.findByLoginForUpdate(USERNAME)).thenReturn(Optional.of(account));
        AuthToken token = token(SESSION_ID);
        when(tokens.findByJti(JTI)).thenReturn(Optional.of(token));
        return token;
    }

    private AuthToken token(String sessionId) {
        var token = new AuthToken();
        token.setAccount(account);
        token.setJti(JTI);
        token.setTokenType(TokenType.REFRESH);
        token.setSessionId(sessionId);
        token.setSessionStartedAt(LOGIN_AT);
        token.setExpiresAt(Instant.MAX);
        return token;
    }

    private void lockAccount() {
        when(accounts.findByIdForUpdate(ACCOUNT_ID)).thenReturn(Optional.of(account));
    }

    private void activeSessions(AuthToken... sessions) {
        when(tokens.findActive(eq(ACCOUNT_ID), eq(TokenType.REFRESH), any(Instant.class)))
                .thenReturn(List.of(sessions));
    }

    private static <E extends BaseException> void assertError(ThrowingCallable call, Class<E> type, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(type, error -> assertThat(error.getErrorCode()).isEqualTo(code));
    }

    private enum InvalidRefreshRow {
        MISSING,
        DIFFERENT_ACCOUNT,
        ACCESS_TOKEN,
        DIFFERENT_SESSION
    }
}
