package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.enums.TokenType;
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
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final int MAX_FAILED_LOGINS = 5;
    private static final Duration LOCKOUT = Duration.ofMinutes(15);

    private final AuthenticationManager authenticationManager;
    private final AccountRepository accounts;
    private final AuthTokenRepository tokens;
    private final TokenBlacklistService blacklist;
    private final TokenService tokenService;
    private final JwtService jwt;
    private final PasswordEncoder encoder;

    public Authentication authenticate(LoginRequest request) {
        return authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.login(), request.password()));
    }

    // Failed attempts must survive a credentials rejection.
    @Transactional(noRollbackFor = {BadCredentialsException.class, LockedException.class})
    public AuthResponse login(LoginRequest request) {
        // Account writes and token issuance use the same lock order: account, then token rows.
        Account lockedAccount = accounts.findByLoginForUpdate(request.login()).orElse(null);
        Instant now = Instant.now();
        if (lockedAccount != null && lockedAccount.isEnabled() && lockedAccount.getLockedUntil() != null) {
            if (lockedAccount.getLockedUntil().isAfter(now)) {
                throw new LockedException("Account is temporarily locked");
            }
            resetLoginAttempts(lockedAccount);
        }

        Authentication authenticated;
        try {
            authenticated = authenticate(request);
        } catch (BadCredentialsException exception) {
            if (lockedAccount != null && lockedAccount.isEnabled()) {
                int failures = lockedAccount.getFailedLoginAttempts() + 1;
                lockedAccount.setFailedLoginAttempts(failures);
                if (failures >= MAX_FAILED_LOGINS) {
                    lockedAccount.setLockedUntil(now.plus(LOCKOUT));
                    throw new LockedException("Account is temporarily locked");
                }
            }
            throw exception;
        }
        Account account = accounts.findByUsername(authenticated.getName())
                .orElseThrow(() -> new UnauthorizedException(ErrorCode.AUTH_BAD_CREDENTIALS));
        resetLoginAttempts(account);
        return tokenService.issuePair(account, UUID.randomUUID().toString());
    }

    private static void resetLoginAttempts(Account account) {
        account.setFailedLoginAttempts(0);
        account.setLockedUntil(null);
    }

    // Only a completed reuse revocation commits with a 401. Other failures roll back.
    @Transactional(noRollbackFor = RefreshReuseException.class)
    public AuthResponse refresh(String value) {
        var claims = jwt.parse(value);
        if (!TokenType.REFRESH.name().equals(claims.get("type", String.class))) {
            throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_TYPE_MISMATCH);
        }
        Account account = accounts.findByLoginForUpdate(claims.getSubject())
                .orElseThrow(() -> new UnauthorizedException(ErrorCode.AUTH_TOKEN_INVALID));
        String sessionId = claims.get("sid", String.class);
        var stored = tokens.findByJti(claims.getId())
                .filter(token -> token.getAccount().getId().equals(account.getId()))
                .filter(token -> token.getTokenType() == TokenType.REFRESH && sessionId.equals(token.getSessionId()))
                .orElseThrow(() -> new UnauthorizedException(ErrorCode.AUTH_TOKEN_INVALID));

        if (stored.isRevoked() || blacklist.isBlacklisted(stored.getJti())) {
            if (stored.getRevokeReason() == RevokeReason.REFRESH_ROTATION) {
                blacklist.revokeAll(account.getId(), RevokeReason.REFRESH_REUSE_DETECTED);
                throw new RefreshReuseException();
            }
            throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_REVOKED);
        }
        if (!account.isEnabled()) {
            throw new ForbiddenException(ErrorCode.AUTH_ACCOUNT_DISABLED);
        }
        if (!stored.getExpiresAt().isAfter(Instant.now())) {
            throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_EXPIRED);
        }

        blacklist.revokeSession(sessionId, RevokeReason.REFRESH_ROTATION);
        return tokenService.issuePair(account, sessionId, stored.getSessionStartedAt());
    }

    @Transactional
    public void logout(AuthPrincipal principal) {
        lockAccount(principal.accountId());
        blacklist.revokeSession(principal.sessionId(), RevokeReason.LOGOUT);
    }

    @Transactional
    public void logoutAll(AuthPrincipal principal) {
        lockAccount(principal.accountId());
        blacklist.revokeAll(principal.accountId(), RevokeReason.LOGOUT_ALL);
    }

    @Transactional(readOnly = true)
    public AccountResponse me(AuthPrincipal principal) {
        return AccountResponse.from(accounts.findById(principal.accountId())
                .orElseThrow(() -> new InvalidRequestException(ErrorCode.ACCOUNT_NOT_FOUND)));
    }

    @Transactional(readOnly = true)
    public List<SessionResponse> sessions(AuthPrincipal principal) {
        return tokens.findActive(principal.accountId(), TokenType.REFRESH, Instant.now()).stream()
                .map(token -> new SessionResponse(token.getSessionId(), token.getSessionStartedAt(),
                        token.getExpiresAt(), token.getSessionId().equals(principal.sessionId())))
                .toList();
    }

    @Transactional
    public void revokeSession(AuthPrincipal principal, String sessionId) {
        lockAccount(principal.accountId());
        boolean owned = tokens.findActive(principal.accountId(), TokenType.REFRESH, Instant.now()).stream()
                .anyMatch(token -> sessionId.equals(token.getSessionId()));
        if (!owned) {
            throw new InvalidRequestException(ErrorCode.SESSION_NOT_FOUND);
        }
        blacklist.revokeSession(sessionId, RevokeReason.SESSION_REVOKED);
    }

    @Transactional
    public void changePassword(AuthPrincipal principal, ChangePasswordRequest request) {
        Account account = lockAccount(principal.accountId());
        if (!encoder.matches(request.oldPassword(), account.getPassword())) {
            throw new InvalidRequestException(ErrorCode.AUTH_OLD_PASSWORD_WRONG);
        }
        if (request.oldPassword().equals(request.newPassword())) {
            throw new InvalidRequestException(ErrorCode.AUTH_PASSWORD_SAME);
        }
        account.setPassword(encoder.encode(request.newPassword()));
        account.setPasswordChangedAt(Instant.now());
        blacklist.revokeAll(account.getId(), RevokeReason.PASSWORD_CHANGED);
    }

    private Account lockAccount(Long id) {
        return accounts.findByIdForUpdate(id)
                .orElseThrow(() -> new InvalidRequestException(ErrorCode.ACCOUNT_NOT_FOUND));
    }
}
