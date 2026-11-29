package az.iktex.organization.structure.testders.controller;

import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.request.ChangeRoleRequest;
import az.iktex.organization.structure.testders.response.AccountResponse;
import az.iktex.organization.structure.testders.security.AuthPrincipal;
import az.iktex.organization.structure.testders.service.AdminAccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin/accounts")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminAccountController {

    private final AdminAccountService accounts;

    @GetMapping
    public List<AccountResponse> list(@RequestParam(required = false) Role role) {
        return accounts.list(role);
    }

    @PatchMapping("/{id}/role")
    public AccountResponse changeRole(@AuthenticationPrincipal AuthPrincipal actor, @PathVariable Long id,
                                      @Valid @RequestBody ChangeRoleRequest request) {
        return accounts.changeRole(actor.accountId(), id, request.role());
    }

    @PatchMapping("/{id}/disable")
    public AccountResponse disable(@AuthenticationPrincipal AuthPrincipal actor, @PathVariable Long id) {
        return accounts.disable(actor.accountId(), id);
    }

    @PatchMapping("/{id}/enable")
    public AccountResponse enable(@PathVariable Long id) {
        return accounts.enable(id);
    }

    @PostMapping("/{id}/revoke-tokens")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeTokens(@PathVariable Long id) {
        accounts.revokeTokens(id);
    }
}
