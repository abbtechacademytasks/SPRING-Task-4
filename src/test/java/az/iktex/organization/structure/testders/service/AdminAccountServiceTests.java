package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.response.AccountResponse;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminAccountServiceTests {

    private static final Long ADMIN_ID = 1L;
    private static final Long ACCOUNT_ID = 42L;
    private static final Instant CREATED_AT = Instant.parse("2026-12-01T12:00:00Z");

    private final AccountRepository accounts = mock(AccountRepository.class);
    private final TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
    private final AdminAccountService service = new AdminAccountService(accounts, blacklist);

    @Test
    void listsAllAccountsByIdOrFiltersByRole() {
        Account admin = account(ADMIN_ID, "admin", Role.ADMIN);
        Account user = account(ACCOUNT_ID, "user", Role.USER);
        when(accounts.findAll(Sort.by("id"))).thenReturn(List.of(admin, user));
        when(accounts.findAllByRoleOrderById(Role.USER)).thenReturn(List.of(user));

        var adminResponse = new AccountResponse(ADMIN_ID, "admin", "admin@example.test", Role.ADMIN, true, CREATED_AT);
        var userResponse = new AccountResponse(ACCOUNT_ID, "user", "user@example.test", Role.USER, true, CREATED_AT);
        assertThat(service.list(null)).containsExactly(adminResponse, userResponse);
        assertThat(service.list(Role.USER)).containsExactly(userResponse);
    }

    @Test
    void changingRoleRevokesTokens() {
        Account account = lockUser();

        assertThat(service.changeRole(ADMIN_ID, ACCOUNT_ID, Role.MANAGER).role()).isEqualTo(Role.MANAGER);
        assertThat(account.getRole()).isEqualTo(Role.MANAGER);
        verify(blacklist).revokeAll(ACCOUNT_ID, RevokeReason.ADMIN_REVOKE);
    }

    @Test
    void settingSameRoleKeepsTokensActive() {
        lockUser();

        assertThat(service.changeRole(ADMIN_ID, ACCOUNT_ID, Role.USER).role()).isEqualTo(Role.USER);
        verifyNoInteractions(blacklist);
    }

    @Test
    void disablingAccountRevokesTokens() {
        Account account = lockUser();

        assertThat(service.disable(ADMIN_ID, ACCOUNT_ID).enabled()).isFalse();
        assertThat(account.isEnabled()).isFalse();
        verify(blacklist).revokeAll(ACCOUNT_ID, RevokeReason.ACCOUNT_DISABLED);
    }

    @Test
    void enablesAccount() {
        Account account = lockUser();
        account.setEnabled(false);

        assertThat(service.enable(ACCOUNT_ID).enabled()).isTrue();
        assertThat(account.isEnabled()).isTrue();
        verifyNoInteractions(blacklist);
    }

    @Test
    void explicitlyRevokesTokensWithoutDisablingAccount() {
        Account account = lockUser();

        service.revokeTokens(ACCOUNT_ID);

        assertThat(account.isEnabled()).isTrue();
        verify(blacklist).revokeAll(ACCOUNT_ID, RevokeReason.ADMIN_REVOKE);
    }

    @Test
    void rejectsRoleChangeAndDisableForCurrentAdminBeforeLocking() {
        assertThatThrownBy(() -> service.changeRole(ADMIN_ID, ADMIN_ID, Role.USER))
                .isInstanceOfSatisfying(InvalidRequestException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_SELF_MODIFICATION));
        assertThatThrownBy(() -> service.disable(ADMIN_ID, ADMIN_ID))
                .isInstanceOfSatisfying(InvalidRequestException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_SELF_MODIFICATION));
        verifyNoInteractions(accounts, blacklist);
    }

    @Test
    void rejectsRevocationForMissingAccount() {
        when(accounts.findByIdForUpdate(ACCOUNT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.revokeTokens(ACCOUNT_ID))
                .isInstanceOfSatisfying(InvalidRequestException.class, error ->
                        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.ACCOUNT_NOT_FOUND));
        verifyNoInteractions(blacklist);
    }

    private Account lockUser() {
        Account user = account(ACCOUNT_ID, "user", Role.USER);
        when(accounts.findByIdForUpdate(ACCOUNT_ID)).thenReturn(Optional.of(user));
        return user;
    }

    private static Account account(Long id, String username, Role role) {
        var account = new Account();
        account.setId(id);
        account.setUsername(username);
        account.setEmail(username + "@example.test");
        account.setRole(role);
        account.setCreatedAt(CREATED_AT);
        return account;
    }
}
