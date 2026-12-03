package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.CourseFullException;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.repository.JdbcEnrollmentRepository;
import az.iktex.organization.structure.testders.response.BulkEnrollmentResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BulkEnrollmentServiceTests {

    private final JdbcEnrollmentRepository repository = mock(JdbcEnrollmentRepository.class);
    private final NestedEnrollmentService nestedService = mock(NestedEnrollmentService.class);
    private final BulkEnrollmentService service = new BulkEnrollmentService(repository, nestedService);

    @ParameterizedTest
    @MethodSource("invalidCourseLists")
    void rejectsInvalidCourseListsBeforeEnrollment(List<Long> courseIds) {
        var exception = assertThrows(InvalidRequestException.class, () -> service.enroll(3L, courseIds));

        assertEquals(ErrorCode.INVALID_COURSE_IDS, exception.getErrorCode());
        verifyNoInteractions(repository, nestedService);
    }

    private static Stream<List<Long>> invalidCourseLists() {
        return Stream.of(null, List.of(), Collections.singletonList(null), List.of(0L), List.of(7L, 7L));
    }

    @Test
    void reportsMissingStudentBeforeEnrollment() {
        var exception = assertThrows(NotFoundException.class, () -> service.enroll(3L, List.of(7L)));

        assertEquals(ErrorCode.STUDENT_NOT_FOUND, exception.getErrorCode());
        assertArrayEquals(new Object[]{"3"}, exception.getArgs());
        verifyNoInteractions(nestedService);
    }

    @Test
    void enrollsInAscendingCourseOrderAndContinuesPastAFullCourse() {
        when(repository.studentExists(3L)).thenReturn(true);
        doThrow(new CourseFullException(7L)).when(nestedService).enroll(3L, 7L);

        var response = service.enroll(3L, List.of(9L, 7L, 5L));

        assertEquals(new BulkEnrollmentResponse(3L, List.of(5L, 9L), List.of(7L)), response);
        var order = inOrder(nestedService);
        order.verify(nestedService).enroll(3L, 5L);
        order.verify(nestedService).enroll(3L, 7L);
        order.verify(nestedService).enroll(3L, 9L);
    }

    @Test
    void stopsAndPropagatesOtherEnrollmentErrors() {
        when(repository.studentExists(3L)).thenReturn(true);
        var duplicate = new AlreadyExistsException(ErrorCode.STUDENT_ALREADY_ENROLLED);
        doThrow(duplicate).when(nestedService).enroll(3L, 7L);

        assertSame(duplicate, assertThrows(AlreadyExistsException.class,
                () -> service.enroll(3L, List.of(7L, 9L))));
        verify(nestedService, never()).enroll(3L, 9L);
    }
}
