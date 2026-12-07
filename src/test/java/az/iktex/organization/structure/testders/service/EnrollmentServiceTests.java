package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Course;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.CourseFullException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.repository.CourseRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class EnrollmentServiceTests {

    private final CourseRepository repository = mock(CourseRepository.class);
    private final EnrollmentService service = new EnrollmentService(repository);

    @Test
    void allowsReservationWhileASeatIsAvailable() {
        givenCourseWithStudentCount(1);

        service.reserveSeat(7L);
    }

    @Test
    void rejectsReservationWhenCourseIsAtCapacity() {
        givenCourseWithStudentCount(2);

        var exception = assertThrows(CourseFullException.class, () -> service.reserveSeat(7L));

        assertEquals(ErrorCode.COURSE_FULL, exception.getErrorCode());
        assertArrayEquals(new Object[]{"7"}, exception.getArgs());
    }

    @Test
    void reportsMissingCourse() {
        when(repository.findById(7L)).thenReturn(Optional.empty());

        var exception = assertThrows(NotFoundException.class, () -> service.reserveSeat(7L));

        assertEquals(ErrorCode.COURSE_NOT_FOUND, exception.getErrorCode());
        assertArrayEquals(new Object[]{"7"}, exception.getArgs());
    }

    private void givenCourseWithStudentCount(int studentCount) {
        var course = new Course();
        course.setCapacity(2);
        when(repository.findById(7L)).thenReturn(Optional.of(course));
        when(repository.countStudentsByCourseId(7L)).thenReturn(studentCount);
    }
}
