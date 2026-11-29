package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.RevokeReason;
import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.response.AccountResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminAccountService {

    private final AccountRepository accounts;
    private final TokenBlacklistService blacklist;

    @Transactional(readOnly = true)
    public List<AccountResponse> list(Role role) {
        List<Account> matches = role == null ? accounts.findAll(Sort.by("id")) : accounts.findAllByRoleOrderById(role);
        return matches.stream().map(AccountResponse::from).toList();
    }

    @Transactional
    public AccountResponse changeRole(Long actorId, Long id, Role role) {
        requireDifferentAccount(actorId, id);
        Account account = lockAccount(id);
        if (account.getRole() != role) {
            account.setRole(role);
            blacklist.revokeAll(id, RevokeReason.ADMIN_REVOKE);
        }
        return AccountResponse.from(account);
    }

    @Transactional
    public AccountResponse disable(Long actorId, Long id) {
        requireDifferentAccount(actorId, id);
        Account account = lockAccount(id);
        account.setEnabled(false);
        blacklist.revokeAll(id, RevokeReason.ACCOUNT_DISABLED);
        return AccountResponse.from(account);
    }

    @Transactional
    public AccountResponse enable(Long id) {
        Account account = lockAccount(id);
        account.setEnabled(true);
        return AccountResponse.from(account);
    }

    @Transactional
    public void revokeTokens(Long id) {
        lockAccount(id);
        blacklist.revokeAll(id, RevokeReason.ADMIN_REVOKE);
    }

    private Account lockAccount(Long id) {
        return accounts.findByIdForUpdate(id)
                .orElseThrow(() -> new InvalidRequestException(ErrorCode.ACCOUNT_NOT_FOUND));
    }

    private static void requireDifferentAccount(Long actorId, Long id) {
        if (actorId.equals(id)) {
            throw new InvalidRequestException(ErrorCode.ACCOUNT_SELF_MODIFICATION);
        }
    }
}
