package az.iktex.organization.structure.testders.repository;

import az.iktex.organization.structure.testders.entity.AuthToken;
import az.iktex.organization.structure.testders.enums.TokenType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {

    Optional<AuthToken> findByJti(String jti);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AuthToken t where t.id = :id")
    Optional<AuthToken> findByIdForUpdate(@Param("id") Long id);

    @Query("select t.id from AuthToken t where t.sessionId = :sessionId and t.revoked = false order by t.id")
    List<Long> findUnrevokedIdsBySessionId(@Param("sessionId") String sessionId);

    @Query("select t.id from AuthToken t where t.account.id = :accountId and t.revoked = false order by t.id")
    List<Long> findUnrevokedIdsByAccountId(@Param("accountId") Long accountId);

    List<AuthToken> findAllBySessionIdAndRevokedFalse(String sessionId);

    List<AuthToken> findAllByAccountIdAndRevokedFalse(Long accountId);

    @Query("""
            select t from AuthToken t
            where t.account.id = :accountId
              and t.tokenType = :type
              and t.revoked = false
              and t.expiresAt > :now
            order by t.issuedAt desc
            """)
    List<AuthToken> findActive(@Param("accountId") Long accountId,
                               @Param("type") TokenType type,
                               @Param("now") Instant now);

    @Modifying
    @Query("delete from AuthToken t where t.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
