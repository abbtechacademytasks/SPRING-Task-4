package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.request.RegisterRequest;
import az.iktex.organization.structure.testders.response.AccountResponse;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AccountRegistrationService {

    private final AccountRepository accountRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public AccountResponse register(RegisterRequest request) {
        Account account = new Account();
        account.setUsername(request.username());
        account.setEmail(request.email());
        account.setPassword(passwordEncoder.encode(request.password()));
        account.setRole(Role.USER);

        try {
            Account saved = accountRepository.saveAndFlush(account);
            return new AccountResponse(saved.getId(), saved.getUsername(), saved.getEmail(),
                    saved.getRole(), saved.isEnabled(), saved.getCreatedAt());
        } catch (DataIntegrityViolationException exception) {
            // The database constraint also handles two simultaneous registrations.
            if (exception.getCause() instanceof ConstraintViolationException violation) {
                if ("uk_account_username".equals(violation.getConstraintName())) {
                    throw new InvalidRequestException(ErrorCode.ACCOUNT_USERNAME_EXISTS);
                }
                if ("uk_account_email".equals(violation.getConstraintName())) {
                    throw new InvalidRequestException(ErrorCode.ACCOUNT_EMAIL_EXISTS);
                }
            }
            throw new InvalidRequestException(ErrorCode.DATA_INTEGRITY_VIOLATION);
        }
    }
}
