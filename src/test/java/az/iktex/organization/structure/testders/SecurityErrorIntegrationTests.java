package az.iktex.organization.structure.testders;

import az.iktex.organization.structure.testders.logging.TraceIdFilter;
import az.iktex.organization.structure.testders.request.RegisterRequest;
import az.iktex.organization.structure.testders.security.RestAccessDeniedHandler;
import az.iktex.organization.structure.testders.service.AccountRegistrationService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class SecurityErrorIntegrationTests {

    private static final String ADMIN_TEST_PATH = "/__test/admin";
    private static final String TRACE_ID = "security-error-test";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private TraceIdFilter traceIdFilter;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter securityFilter;

    @Autowired
    private AccountRegistrationService registrationService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(traceIdFilter, securityFilter)
                .build();
    }

    @Test
    void anonymousRequestReturnsLocalized401WithTraceId() throws Exception {
        mvc.perform(get("/api/students").param("lang", "rus").header("X-Trace-Id", TRACE_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("ERR-2700"))
                .andExpect(jsonPath("$.message").value("Требуется вход"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(header().string("X-Trace-Id", TRACE_ID));
    }

    @Test
    void authenticatedUserWithoutAdminRoleGetsLocalized403WithTraceId() throws Exception {
        String username = "test_" + UUID.randomUUID().toString().replace("-", "");
        String password = "Test-" + UUID.randomUUID() + "-a9";
        registrationService.register(new RegisterRequest(username, username + "@example.test", password));
        String credentials = Base64.getEncoder()
                .encodeToString((username + ":" + password).getBytes(StandardCharsets.UTF_8));

        mvc.perform(get(ADMIN_TEST_PATH).param("lang", "rus")
                        .header("Authorization", "Basic " + credentials)
                        .header("X-Trace-Id", TRACE_ID))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("ERR-2707"))
                .andExpect(jsonPath("$.message").value("Доступ запрещён"))
                .andExpect(jsonPath("$.traceId").value(TRACE_ID))
                .andExpect(header().string("X-Trace-Id", TRACE_ID));
    }

    @TestConfiguration
    static class AdminTestSecurity {

        @Bean
        @Order(1)
        SecurityFilterChain adminTestChain(HttpSecurity http, RestAccessDeniedHandler deniedHandler) throws Exception {
            // Basic authentication is limited to this fixture until the application has a JWT filter.
            return http.securityMatcher(ADMIN_TEST_PATH)
                    .httpBasic(Customizer.withDefaults())
                    .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("ADMIN"))
                    .exceptionHandling(exceptions -> exceptions.accessDeniedHandler(deniedHandler))
                    .build();
        }
    }
}
