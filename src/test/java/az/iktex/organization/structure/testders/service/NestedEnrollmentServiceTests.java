package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.CourseFullException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.repository.JdbcEnrollmentRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NestedEnrollmentServiceTests {

    private final JdbcEnrollmentRepository repository = mock(JdbcEnrollmentRepository.class);
    private final NestedEnrollmentService service = new NestedEnrollmentService(repository);

    @Test
    void insertsEnrollmentAndAllowsTheLastSeat() {
        when(repository.lockCourse(7L)).thenReturn(Optional.of(2));
        when(repository.countStudents(7L)).thenReturn(2);

        service.enroll(3L, 7L);

        var order = inOrder(repository);
        order.verify(repository).lockCourse(7L);
        order.verify(repository).isEnrolled(3L, 7L);
        order.verify(repository).enroll(3L, 7L);
        order.verify(repository).countStudents(7L);
    }

    @Test
    void signalsWhenTheInsertExceedsCourseCapacity() {
        when(repository.lockCourse(7L)).thenReturn(Optional.of(2));
        when(repository.countStudents(7L)).thenReturn(3);

        var exception = assertThrows(CourseFullException.class, () -> service.enroll(3L, 7L));

        assertEquals(ErrorCode.COURSE_FULL, exception.getErrorCode());
        assertArrayEquals(new Object[]{"7"}, exception.getArgs());
        verify(repository).enroll(3L, 7L);
    }

    @Test
    void rejectsDuplicateBeforeInsertingEnrollment() {
        when(repository.lockCourse(7L)).thenReturn(Optional.of(2));
        when(repository.isEnrolled(3L, 7L)).thenReturn(true);

        var exception = assertThrows(AlreadyExistsException.class, () -> service.enroll(3L, 7L));

        assertEquals(ErrorCode.STUDENT_ALREADY_ENROLLED, exception.getErrorCode());
        verify(repository, never()).enroll(3L, 7L);
    }

    @Test
    void rejectsMissingCourseBeforeInsertingEnrollment() {
        when(repository.lockCourse(7L)).thenReturn(Optional.empty());

        var exception = assertThrows(NotFoundException.class, () -> service.enroll(3L, 7L));

        assertEquals(ErrorCode.COURSE_NOT_FOUND, exception.getErrorCode());
        assertArrayEquals(new Object[]{"7"}, exception.getArgs());
        verify(repository, never()).enroll(3L, 7L);
    }
}
