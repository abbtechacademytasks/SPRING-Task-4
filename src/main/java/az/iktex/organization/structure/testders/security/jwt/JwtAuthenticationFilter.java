package az.iktex.organization.structure.testders.security.jwt;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.TokenType;
import az.iktex.organization.structure.testders.exception.BaseException;
import az.iktex.organization.structure.testders.exception.ForbiddenException;
import az.iktex.organization.structure.testders.exception.UnauthorizedException;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.security.AuthPrincipal;
import az.iktex.organization.structure.testders.service.TokenBlacklistService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.NonNull;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import java.io.IOException;
import java.util.List;
import java.util.Set;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> PUBLIC_AUTH_PATHS =
            Set.of("/api/auth/register", "/api/auth/login", "/api/auth/refresh");

    private final JwtService jwt;
    private final TokenBlacklistService blacklist;
    private final AccountRepository accounts;
    private final HandlerExceptionResolver resolver;

    public JwtAuthenticationFilter(JwtService jwt, TokenBlacklistService blacklist, AccountRepository accounts,
                                   @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.jwt = jwt;
        this.blacklist = blacklist;
        this.accounts = accounts;
        this.resolver = resolver;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "POST".equals(request.getMethod()) && PUBLIC_AUTH_PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            chain.doFilter(request, response);
            return;
        }

        AuthPrincipal principal;
        try {
            var claims = jwt.parse(header.substring(7));
            if (!TokenType.ACCESS.name().equals(claims.get("type", String.class))) {
                throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_TYPE_MISMATCH);
            }
            String jti = claims.getId();
            if (blacklist.isBlacklisted(jti)) {
                throw new UnauthorizedException(ErrorCode.AUTH_TOKEN_REVOKED);
            }
            Account account = accounts.findByUsername(claims.getSubject())
                    .orElseThrow(() -> new UnauthorizedException(ErrorCode.AUTH_TOKEN_INVALID));
            if (!account.isEnabled()) {
                throw new ForbiddenException(ErrorCode.AUTH_ACCOUNT_DISABLED);
            }
            principal = new AuthPrincipal(account.getId(), account.getUsername(), account.getRole(), jti,
                    claims.get("sid", String.class));
        } catch (BaseException exception) {
            SecurityContextHolder.clearContext();
            resolver.resolveException(request, response, null, exception);
            return;
        }

        var authentication = UsernamePasswordAuthenticationToken.authenticated(principal, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + principal.role().name())));
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        MDC.put("username", principal.username());
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove("username");
        }
    }
}
