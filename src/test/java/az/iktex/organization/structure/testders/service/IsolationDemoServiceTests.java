package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Course;
import az.iktex.organization.structure.testders.entity.Employee;
import az.iktex.organization.structure.testders.entity.Student;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.BusinessException;
import az.iktex.organization.structure.testders.exception.CourseFullException;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.repository.CourseRepository;
import az.iktex.organization.structure.testders.repository.EmployeeRepository;
import az.iktex.organization.structure.testders.repository.StudentRepository;
import az.iktex.organization.structure.testders.response.EnrollmentAttemptResponse;
import az.iktex.organization.structure.testders.response.SalaryChangeResponse;
import az.iktex.organization.structure.testders.response.SalaryReportResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IsolationDemoServiceTests {

    private final EmployeeRepository employeeRepository = mock(EmployeeRepository.class);
    private final CourseRepository courseRepository = mock(CourseRepository.class);
    private final StudentRepository studentRepository = mock(StudentRepository.class);
    private final IsolationDemoService service = new IsolationDemoService(
            employeeRepository, courseRepository, studentRepository);

    @ParameterizedTest
    @CsvSource({"READ_COMMITTED,150", "REPEATABLE_READ,100"})
    void reportsBothObservedAveragesAndTheIsolationLevel(String isolation, double secondAverage) {
        when(employeeRepository.findAverageSalaryByDepartmentId(5L)).thenReturn(100.0, secondAverage);

        assertEquals(new SalaryReportResponse(100.0, secondAverage, isolation), average(isolation, 0));
        verify(employeeRepository, times(2)).findAverageSalaryByDepartmentId(5L);
    }

    @ParameterizedTest
    @CsvSource({"READ_COMMITTED,-1", "READ_COMMITTED,15001", "REPEATABLE_READ,-1", "REPEATABLE_READ,15001"})
    void rejectsInvalidAverageDelayBeforeReading(String isolation, long delay) {
        var exception = assertThrows(InvalidRequestException.class, () -> average(isolation, delay));

        assertEquals(ErrorCode.INVALID_DELAY, exception.getErrorCode());
        verifyNoInteractions(employeeRepository);
    }

    @Test
    void restoresInterruptedStatusAndAbortsBeforeSecondRead() {
        when(employeeRepository.findAverageSalaryByDepartmentId(5L)).thenReturn(100.0);

        try {
            Thread.currentThread().interrupt();
            var exception = assertThrows(BusinessException.class, () -> service.averageReadCommitted(5L, 1));

            assertEquals(ErrorCode.OPERATION_INTERRUPTED, exception.getErrorCode());
            assertInstanceOf(InterruptedException.class, exception.getCause());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }

        verify(employeeRepository).findAverageSalaryByDepartmentId(5L);
    }

    @ParameterizedTest
    @ValueSource(strings = {"READ_COMMITTED", "REPEATABLE_READ"})
    void appliesAndRoundsSalaryIncrease(String isolation) {
        var employee = new Employee();
        var originalSalary = new BigDecimal("100.00");
        employee.setSalary(originalSalary);
        when(employeeRepository.findById(7L)).thenReturn(Optional.of(employee));

        var result = raise(isolation, new BigDecimal("0.125"), 0);

        var expectedSalary = new BigDecimal("100.13");
        assertEquals(new SalaryChangeResponse(7L, originalSalary, expectedSalary, isolation), result);
        assertEquals(expectedSalary, employee.getSalary());
    }

    @ParameterizedTest
    @CsvSource(value = {"READ_COMMITTED,NULL", "READ_COMMITTED,0", "REPEATABLE_READ,NULL", "REPEATABLE_READ,0"},
            nullValues = "NULL")
    void rejectsMissingOrNonPositiveRaiseBeforeReading(String isolation, BigDecimal amount) {
        var exception = assertThrows(InvalidRequestException.class, () -> raise(isolation, amount, 0));

        assertEquals(ErrorCode.INVALID_RAISE_AMOUNT, exception.getErrorCode());
        verifyNoInteractions(employeeRepository);
    }

    @ParameterizedTest
    @CsvSource({"READ_COMMITTED,-1", "READ_COMMITTED,15001", "REPEATABLE_READ,-1", "REPEATABLE_READ,15001"})
    void rejectsInvalidRaiseDelayBeforeReading(String isolation, long delay) {
        var exception = assertThrows(InvalidRequestException.class, () -> raise(isolation, BigDecimal.ONE, delay));

        assertEquals(ErrorCode.INVALID_DELAY, exception.getErrorCode());
        verifyNoInteractions(employeeRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"READ_COMMITTED", "REPEATABLE_READ"})
    void reportsMissingEmployee(String isolation) {
        when(employeeRepository.findById(7L)).thenReturn(Optional.empty());

        var exception = assertThrows(NotFoundException.class, () -> raise(isolation, BigDecimal.ONE, 0));

        assertEquals(ErrorCode.EMPLOYEE_NOT_FOUND, exception.getErrorCode());
        assertArrayEquals(new Object[]{"7"}, exception.getArgs());
    }

    @ParameterizedTest
    @CsvSource({"REPEATABLE_READ,-1", "REPEATABLE_READ,15001", "SERIALIZABLE,-1", "SERIALIZABLE,15001"})
    void rejectsInvalidEnrollmentDelayBeforeReading(String isolation, long delay) {
        var exception = assertThrows(InvalidRequestException.class, () -> enroll(isolation, delay));

        assertEquals(ErrorCode.INVALID_DELAY, exception.getErrorCode());
        verifyNoInteractions(studentRepository, courseRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPEATABLE_READ", "SERIALIZABLE"})
    void reportsMissingStudentBeforeLookingUpCourse(String isolation) {
        when(studentRepository.findByIdWithCourses(3L)).thenReturn(Optional.empty());

        var exception = assertThrows(NotFoundException.class, () -> enroll(isolation, 0));

        assertEquals(ErrorCode.STUDENT_NOT_FOUND, exception.getErrorCode());
        assertArrayEquals(new Object[]{"3"}, exception.getArgs());
        verifyNoInteractions(courseRepository);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPEATABLE_READ", "SERIALIZABLE"})
    void reportsMissingCourse(String isolation) {
        givenStudent();
        when(courseRepository.findById(9L)).thenReturn(Optional.empty());

        var exception = assertThrows(NotFoundException.class, () -> enroll(isolation, 0));

        assertEquals(ErrorCode.COURSE_NOT_FOUND, exception.getErrorCode());
        assertArrayEquals(new Object[]{"9"}, exception.getArgs());
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPEATABLE_READ", "SERIALIZABLE"})
    void rejectsDuplicateEnrollment(String isolation) {
        var student = givenStudent();
        givenCourse();
        when(studentRepository.existsByIdAndCoursesId(3L, 9L)).thenReturn(true);

        var exception = assertThrows(AlreadyExistsException.class, () -> enroll(isolation, 0));

        assertEquals(ErrorCode.STUDENT_ALREADY_ENROLLED, exception.getErrorCode());
        assertTrue(student.getCourses().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPEATABLE_READ", "SERIALIZABLE"})
    void rejectsEnrollmentAtCapacityWithoutChangingEitherSide(String isolation) {
        var student = givenStudent();
        var course = givenCourse();
        when(courseRepository.countStudentsByCourseId(9L)).thenReturn(2);

        var exception = assertThrows(CourseFullException.class, () -> enroll(isolation, 0));

        assertEquals(ErrorCode.COURSE_FULL, exception.getErrorCode());
        assertArrayEquals(new Object[]{"9"}, exception.getArgs());
        assertTrue(student.getCourses().isEmpty());
        assertTrue(course.getStudents().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPEATABLE_READ", "SERIALIZABLE"})
    void enrollsInTheLastAvailableSeatAndReportsThePriorCount(String isolation) {
        var student = givenStudent();
        var course = givenCourse();
        when(courseRepository.countStudentsByCourseId(9L)).thenReturn(1);

        var result = enroll(isolation, 0);

        assertEquals(new EnrollmentAttemptResponse(9L, 3L, 1, 2, isolation), result);
        assertEquals(Set.of(course), student.getCourses());
        assertEquals(Set.of(student), course.getStudents());
    }

    private SalaryReportResponse average(String isolation, long delay) {
        return "READ_COMMITTED".equals(isolation)
                ? service.averageReadCommitted(5L, delay)
                : service.averageRepeatableRead(5L, delay);
    }

    private SalaryChangeResponse raise(String isolation, BigDecimal amount, long delay) {
        return "READ_COMMITTED".equals(isolation)
                ? service.raiseReadCommitted(7L, amount, delay)
                : service.raiseRepeatableRead(7L, amount, delay);
    }

    private EnrollmentAttemptResponse enroll(String isolation, long delay) {
        return "REPEATABLE_READ".equals(isolation)
                ? service.enrollRepeatableRead(9L, 3L, delay)
                : service.enrollSerializable(9L, 3L, delay);
    }

    private Student givenStudent() {
        var student = new Student();
        when(studentRepository.findByIdWithCourses(3L)).thenReturn(Optional.of(student));
        return student;
    }

    private Course givenCourse() {
        var course = new Course();
        course.setCapacity(2);
        when(courseRepository.findById(9L)).thenReturn(Optional.of(course));
        return course;
    }
}
