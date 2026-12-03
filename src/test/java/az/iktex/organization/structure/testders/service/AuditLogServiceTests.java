package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.AuditLog;
import az.iktex.organization.structure.testders.enums.AuditStatus;
import az.iktex.organization.structure.testders.repository.AuditLogRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AuditLogServiceTests {
    @Test
    void storesTheActionAndItsOutcome() {
        var logs = mock(AuditLogRepository.class);
        var service = new AuditLogService(logs);

        service.log("RAISE_SALARY", "Employee", 42L, AuditStatus.FAILED, "Salary limit exceeded");

        var saved = ArgumentCaptor.forClass(AuditLog.class);
        verify(logs).save(saved.capture());
        assertThat(saved.getValue().getAction()).isEqualTo("RAISE_SALARY");
        assertThat(saved.getValue().getEntityName()).isEqualTo("Employee");
        assertThat(saved.getValue().getEntityId()).isEqualTo(42L);
        assertThat(saved.getValue().getStatus()).isEqualTo(AuditStatus.FAILED);
        assertThat(saved.getValue().getMessage()).isEqualTo("Salary limit exceeded");
    }
}
