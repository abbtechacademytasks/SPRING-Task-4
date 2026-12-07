package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.response.AuthResponse;
import az.iktex.organization.structure.testders.security.jwt.IssuedToken;
import az.iktex.organization.structure.testders.security.jwt.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@Service
@RequiredArgsConstructor
public class TokenService {

    private final JwtService jwt;
    private final AuthTokenRepository tokens;

    @Transactional(propagation = Propagation.MANDATORY)
    public AuthResponse issuePair(Account account, String sessionId) {
        return issuePair(account, sessionId, Instant.now());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public AuthResponse issuePair(Account account, String sessionId, Instant loginAt) {
        IssuedToken access = jwt.generate(account, TokenType.ACCESS, sessionId);
        IssuedToken refresh = jwt.generate(account, TokenType.REFRESH, sessionId);
        tokens.saveAll(List.of(toRow(account, sessionId, loginAt, access), toRow(account, sessionId, loginAt, refresh)));
        return new AuthResponse("Bearer", access.value(), lifetime(access), refresh.value(), lifetime(refresh));
    }

    private static AuthToken toRow(Account account, String sessionId, Instant loginAt, IssuedToken issued) {
        var row = new AuthToken();
        row.setJti(issued.jti());
        row.setSessionId(sessionId);
        row.setSessionStartedAt(loginAt);
        row.setTokenType(issued.type());
        row.setAccount(account);
        row.setIssuedAt(issued.issuedAt());
        row.setExpiresAt(issued.expiresAt());
        return row;
    }

    private static long lifetime(IssuedToken issued) {
        return Duration.between(issued.issuedAt(), issued.expiresAt()).toSeconds();
    }
}
