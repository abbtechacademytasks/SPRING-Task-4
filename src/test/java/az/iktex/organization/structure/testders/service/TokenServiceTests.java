package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.response.AuthResponse;
import az.iktex.organization.structure.testders.security.jwt.IssuedToken;
import az.iktex.organization.structure.testders.security.jwt.JwtService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TokenServiceTests {

    private final JwtService jwt = mock(JwtService.class);
    private final AuthTokenRepository tokens = mock(AuthTokenRepository.class);
    private final TokenService service = new TokenService(jwt, tokens);

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void persistsBothTokensAndReturnsTheirLifetimes(boolean existingSession) {
        var account = new Account();
        String sessionId = "session-1";
        Instant issuedAt = Instant.parse("2026-12-01T12:00:00Z");
        Instant originalLogin = issuedAt.minusSeconds(900);
        var access = new IssuedToken("access-value", "access-id", TokenType.ACCESS, issuedAt,
                issuedAt.plusSeconds(300));
        var refresh = new IssuedToken("refresh-value", "refresh-id", TokenType.REFRESH, issuedAt,
                issuedAt.plusSeconds(3600));
        when(jwt.generate(account, TokenType.ACCESS, sessionId)).thenReturn(access);
        when(jwt.generate(account, TokenType.REFRESH, sessionId)).thenReturn(refresh);

        Instant before = Instant.now();
        AuthResponse response = existingSession
                ? service.issuePair(account, sessionId, originalLogin)
                : service.issuePair(account, sessionId);
        Instant after = Instant.now();

        assertThat(response).isEqualTo(new AuthResponse("Bearer", "access-value", 300, "refresh-value", 3600));
        ArgumentCaptor<List<AuthToken>> saved = ArgumentCaptor.captor();
        verify(tokens).saveAll(saved.capture());
        assertThat(saved.getValue()).satisfiesExactly(
                row -> assertToken(row, access, account, sessionId),
                row -> assertToken(row, refresh, account, sessionId));

        Instant loginAt = saved.getValue().getFirst().getSessionStartedAt();
        assertThat(saved.getValue()).extracting(AuthToken::getSessionStartedAt).containsExactly(loginAt, loginAt);
        if (existingSession) {
            assertThat(loginAt).isEqualTo(originalLogin);
        } else {
            assertThat(loginAt).isBetween(before, after);
        }
    }

    private static void assertToken(AuthToken actual, IssuedToken expected, Account account, String sessionId) {
        assertThat(actual.getJti()).isEqualTo(expected.jti());
        assertThat(actual.getTokenType()).isEqualTo(expected.type());
        assertThat(actual.getAccount()).isSameAs(account);
        assertThat(actual.getSessionId()).isEqualTo(sessionId);
        assertThat(actual.getIssuedAt()).isEqualTo(expected.issuedAt());
        assertThat(actual.getExpiresAt()).isEqualTo(expected.expiresAt());
        assertThat(actual.isRevoked()).isFalse();
    }
}
