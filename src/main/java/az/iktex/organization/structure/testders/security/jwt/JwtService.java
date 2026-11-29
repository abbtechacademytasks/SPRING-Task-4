package az.iktex.organization.structure.testders.security.jwt;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.exception.UnauthorizedException;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private final JwtProperties properties;
    private final SecretKey key;
    private final JwtParser parser;

    public JwtService(JwtProperties properties) {
        this.properties = properties;
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(properties.secret());
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw new IllegalStateException("JWT_SECRET must be Base64 with at least 32 decoded bytes");
        }
        if (decoded.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be Base64 with at least 32 decoded bytes");
        }
        validateTtl(properties.accessTokenTtl());
        validateTtl(properties.refreshTokenTtl());
        this.key = Keys.hmacShaKeyFor(decoded);
        this.parser = Jwts.parser().verifyWith(key).requireIssuer(properties.issuer()).build();
    }

    public IssuedToken generate(Account account, TokenType type, String sessionId) {
        String jti = UUID.randomUUID().toString();
        Instant issued = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Duration ttl = type == TokenType.ACCESS ? properties.accessTokenTtl() : properties.refreshTokenTtl();
        Instant expires = issued.plus(ttl);
        var builder = Jwts.builder()
                .issuer(properties.issuer())
                .subject(account.getUsername())
                .id(jti)
                .claim("sid", sessionId)
                .claim("type", type.name())
                .issuedAt(Date.from(issued))
                .expiration(Date.from(expires));
        if (type == TokenType.ACCESS) {
            builder.claim("role", account.getRole().name());
        }
        return new IssuedToken(builder.signWith(key).compact(), jti, type, issued, expires);
    }

    public Claims parse(String value) {
        try {
            Claims claims = parser.parseSignedClaims(value).getPayload();
            if (claims.getSubject() == null || claims.getSubject().isBlank()
                    || claims.getIssuedAt() == null || claims.getExpiration() == null) {
                throw new IllegalArgumentException("Missing required claims");
            }
            requireUuid(claims.getId());
            requireUuid(claims.get("sid", String.class));
            TokenType.valueOf(claims.get("type", String.class));
            return claims;
        } catch (ExpiredJwtException exception) {
            throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_EXPIRED);
        } catch (JwtException | IllegalArgumentException | NullPointerException exception) {
            throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_INVALID);
        }
    }

    private static void requireUuid(String value) {
        if (value == null || value.length() != 36 || !UUID.fromString(value).toString().equals(value)) {
            throw new IllegalArgumentException("Invalid token identifier");
        }
    }

    private static void validateTtl(Duration ttl) {
        if (ttl == null || ttl.toSeconds() < 1) {
            throw new IllegalStateException("JWT lifetimes must be at least one second");
        }
    }
}
