package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.request.RegisterRequest;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.sql.SQLException;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AccountRegistrationServiceTests {

    private final AccountRepository repository = mock(AccountRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final AccountRegistrationService service = new AccountRegistrationService(repository, encoder);
    private final RegisterRequest request = new RegisterRequest("ana", "ana@example.test", "SamplePass123");

    @Test
    void savesHashAndAssignsUserRole() {
        Instant createdAt = Instant.parse("2026-12-06T10:00:00Z");
        when(repository.saveAndFlush(any(Account.class))).thenAnswer(invocation -> {
            Account account = invocation.getArgument(0);
            account.setId(42L);
            account.setCreatedAt(createdAt);
            return account;
        });

        var response = service.register(request);

        var saved = ArgumentCaptor.forClass(Account.class);
        verify(repository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getPassword()).isNotEqualTo(request.password());
        assertThat(encoder.matches(request.password(), saved.getValue().getPassword())).isTrue();
        assertThat(response.id()).isEqualTo(42L);
        assertThat(response.role()).isEqualTo(Role.USER);
        assertThat(response.enabled()).isTrue();
        assertThat(response.createdAt()).isEqualTo(createdAt);
    }

    @ParameterizedTest
    @CsvSource({
            "uk_account_username, ACCOUNT_USERNAME_EXISTS",
            "uk_account_email, ACCOUNT_EMAIL_EXISTS",
            "other_constraint, DATA_INTEGRITY_VIOLATION"
    })
    void mapsConstraintFailureToSafeErrorCode(String constraint, ErrorCode expected) {
        var cause = new ConstraintViolationException("database failure", new SQLException(), constraint);
        when(repository.saveAndFlush(any(Account.class)))
                .thenThrow(new DataIntegrityViolationException("database failure", cause));

        assertThatThrownBy(() -> service.register(request))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(expected));
    }

    @Test
    void mapsADataIntegrityFailureWithoutAKnownCause() {
        when(repository.saveAndFlush(any(Account.class)))
                .thenThrow(new DataIntegrityViolationException("database failure"));

        assertThatThrownBy(() -> service.register(request))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DATA_INTEGRITY_VIOLATION));
    }
}
