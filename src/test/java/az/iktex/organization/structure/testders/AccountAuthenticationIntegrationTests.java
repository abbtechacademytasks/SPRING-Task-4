package az.iktex.organization.structure.testders;

import az.iktex.organization.structure.testders.request.LoginRequest;
import az.iktex.organization.structure.testders.request.RegisterRequest;
import az.iktex.organization.structure.testders.service.AccountRegistrationService;
import az.iktex.organization.structure.testders.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Transactional
class AccountAuthenticationIntegrationTests {

    @Autowired
    private AccountRegistrationService registrationService;

    @Autowired
    private AuthService authService;

    @Test
    void authenticatesByEmailAndRejectsAnIncorrectPassword() {
        String username = "auth_" + UUID.randomUUID().toString().replace("-", "");
        String email = username + "@example.test";
        String password = "Test-" + UUID.randomUUID() + "-a9";
        registrationService.register(new RegisterRequest(username, email, password));

        var authenticated = authService.authenticate(new LoginRequest(email, password));

        assertThat(authenticated.isAuthenticated()).isTrue();
        assertThat(authenticated.getName()).isEqualTo(username);
        assertThat(authenticated.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .contains("ROLE_USER");
        assertThatThrownBy(() -> authService.authenticate(new LoginRequest(email, password + "x")))
                .isInstanceOf(BadCredentialsException.class);
    }
}
