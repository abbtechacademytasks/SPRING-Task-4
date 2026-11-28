package az.iktex.organization.structure.testders.config;

import az.iktex.organization.structure.testders.repository.AuthTokenRepository;
import az.iktex.organization.structure.testders.repository.TokenBlacklistRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@EnableScheduling
@RequiredArgsConstructor
public class TokenCleanupJob {

    private final TokenBlacklistRepository blacklist;
    private final AuthTokenRepository tokens;

    @Transactional
    @Scheduled(cron = "${app.security.token-cleanup-cron}")
    public void cleanup() {
        MDC.put("traceId", "cleanup-" + UUID.randomUUID());
        try {
            Instant now = Instant.now();
            log.info("Token cleanup: token_blacklist={}, auth_tokens={} rows deleted",
                    blacklist.deleteExpired(now), tokens.deleteExpired(now));
        } finally {
            MDC.remove("traceId");
        }
    }
}
