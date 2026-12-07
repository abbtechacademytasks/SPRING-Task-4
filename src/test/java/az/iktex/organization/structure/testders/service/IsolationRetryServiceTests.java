package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.exception.CourseFullException;
import az.iktex.organization.structure.testders.response.EnrollmentAttemptResponse;
import az.iktex.organization.structure.testders.response.SalaryChangeResponse;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IsolationRetryServiceTests {

    private final IsolationDemoService transactionService = mock(IsolationDemoService.class);
    private final IsolationRetryService service = new IsolationRetryService(transactionService);

    @Test
    void stopsAfterThreeFailedAttemptsAndPropagatesTheLastConflict() {
        var firstConflict = new CannotAcquireLockException("first conflict");
        var finalConflict = new CannotAcquireLockException("final conflict");
        when(transactionService.raiseRepeatableRead(1L, BigDecimal.TEN, 0))
                .thenThrow(firstConflict, firstConflict, finalConflict)
                .thenThrow(new AssertionError("Unexpected fourth attempt"));

        assertSame(finalConflict, assertThrows(CannotAcquireLockException.class,
                () -> service.raise(1L, BigDecimal.TEN, 0)));
        verify(transactionService, times(3)).raiseRepeatableRead(1L, BigDecimal.TEN, 0);
    }

    @Test
    void doesNotRetryBusinessConflict() {
        var courseFull = new CourseFullException(1L);
        when(transactionService.enrollSerializable(1L, 2L, 0)).thenThrow(courseFull);

        assertSame(courseFull, assertThrows(CourseFullException.class, () -> service.enroll(1L, 2L, 0)));
        verify(transactionService).enrollSerializable(1L, 2L, 0);
    }

    @Test
    void returnsTheSuccessfulRaiseWithoutFurtherCalls() {
        var response = new SalaryChangeResponse(1L, BigDecimal.TEN, new BigDecimal("20"), "REPEATABLE_READ");
        when(transactionService.raiseRepeatableRead(1L, BigDecimal.TEN, 0))
                .thenThrow(new CannotAcquireLockException("conflict")).thenReturn(response);

        assertSame(response, service.raise(1L, BigDecimal.TEN, 0));
        verify(transactionService, times(2)).raiseRepeatableRead(1L, BigDecimal.TEN, 0);
    }

    @Test
    void allowsEnrollmentToSucceedOnTheLastAttempt() {
        var conflict = new CannotAcquireLockException("conflict");
        var response = new EnrollmentAttemptResponse(1L, 2L, 0, 1, "SERIALIZABLE");
        when(transactionService.enrollSerializable(1L, 2L, 100))
                .thenThrow(conflict, conflict).thenReturn(response);

        assertSame(response, service.enroll(1L, 2L, 100));
        verify(transactionService, times(3)).enrollSerializable(1L, 2L, 100);
    }
}
