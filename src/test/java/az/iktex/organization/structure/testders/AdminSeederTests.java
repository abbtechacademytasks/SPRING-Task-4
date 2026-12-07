package az.iktex.organization.structure.testders;

import az.iktex.organization.structure.testders.entity.Account;
import az.iktex.organization.structure.testders.enums.Role;
import az.iktex.organization.structure.testders.repository.AccountRepository;
import az.iktex.organization.structure.testders.security.AdminSeeder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminSeederTests {

    private final AccountRepository repository = mock(AccountRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @Test
    void createsAnAdminOnceAndSavesAHash() {
        String password = "example-password";
        when(repository.existsByRole(Role.ADMIN)).thenReturn(false, true);
        var seeder = new AdminSeeder(repository, encoder, "admin", "admin@example.test", password);

        seeder.run();
        seeder.run();

        var saved = ArgumentCaptor.forClass(Account.class);
        verify(repository, times(1)).save(saved.capture());
        assertThat(saved.getValue().getRole()).isEqualTo(Role.ADMIN);
        assertThat(saved.getValue().getPassword()).isNotEqualTo(password);
        assertThat(encoder.matches(password, saved.getValue().getPassword())).isTrue();
    }

    @Test
    void doesNotCreateAnAdminWithoutConfiguredCredentials() {
        new AdminSeeder(repository, encoder, "admin", "admin@example.test", "").run();

        verify(repository, never()).save(any(Account.class));
    }
}
