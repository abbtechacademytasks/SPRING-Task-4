package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Course;
import az.iktex.organization.structure.testders.entity.Student;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.BusinessException;
import az.iktex.organization.structure.testders.exception.CourseFullException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.mapper.StudentMapper;
import az.iktex.organization.structure.testders.repository.CourseRepository;
import az.iktex.organization.structure.testders.repository.StudentRepository;
import az.iktex.organization.structure.testders.request.StudentRequest;
import az.iktex.organization.structure.testders.response.StudentResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StudentServiceTests {

    private final StudentRepository studentRepository = mock(StudentRepository.class);
    private final CourseRepository courseRepository = mock(CourseRepository.class);
    private final StudentMapper mapper = mock(StudentMapper.class);
    private final EnrollmentService enrollmentService = mock(EnrollmentService.class);
    private final StudentService service = new StudentService(studentRepository, courseRepository, mapper, enrollmentService);

    private final StudentRequest request = new StudentRequest("Leyla", "Aliyeva", 20);
    private final StudentResponse response = new StudentResponse(7L, "Leyla", "Aliyeva", 20, Set.of());
    private final Student student = new Student();
    private final Course course = new Course();

    @Test
    void createsStudentAndMapsSavedEntity() {
        Student saved = new Student();
        when(mapper.toEntity(request)).thenReturn(student);
        when(studentRepository.save(student)).thenReturn(saved);
        when(mapper.toResponse(saved)).thenReturn(response);

        assertThat(service.create(request)).isEqualTo(response);
    }

    @Test
    void retrievesStudentDetailsWithCourses() {
        when(studentRepository.findByIdWithCourses(7L)).thenReturn(Optional.of(student));
        when(mapper.toDetailResponse(student)).thenReturn(response);

        assertThat(service.getById(7L)).isEqualTo(response);
    }

    @Test
    void rejectsUnknownStudentOnRead() {
        var error = assertThrows(NotFoundException.class, () -> service.getById(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("7");
        verifyNoInteractions(mapper);
    }

    @Test
    void listsAllStudents() {
        var students = List.of(student);
        when(studentRepository.findAll()).thenReturn(students);
        when(mapper.toResponseList(students)).thenReturn(List.of(response));

        assertThat(service.getAll()).containsExactly(response);
    }

    @Test
    void listsStudentsWithoutCourses() {
        var students = List.of(student);
        when(studentRepository.findAllWithoutCourses()).thenReturn(students);
        when(mapper.toResponseList(students)).thenReturn(List.of(response));

        assertThat(service.getAllWithoutCourses()).containsExactly(response);
    }

    @Test
    void updatesExistingStudent() {
        when(studentRepository.findById(7L)).thenReturn(Optional.of(student));
        when(mapper.toResponse(student)).thenReturn(response);

        assertThat(service.update(7L, request)).isEqualTo(response);
        verify(mapper).updateEntity(request, student);
    }

    @Test
    void rejectsUnknownStudentOnUpdate() {
        var error = assertThrows(NotFoundException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_FOUND);
        verifyNoInteractions(mapper);
    }

    @Test
    void deletesExistingStudent() {
        when(studentRepository.findById(7L)).thenReturn(Optional.of(student));

        service.delete(7L);

        verify(studentRepository).delete(student);
    }

    @Test
    void rejectsUnknownStudentOnDelete() {
        var error = assertThrows(NotFoundException.class, () -> service.delete(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_FOUND);
        verify(studentRepository, never()).delete(any());
    }

    @Test
    void enrollsStudentAfterReservingSeat() {
        givenStudentAndCourse();

        service.enroll(7L, 3L);

        verify(enrollmentService).reserveSeat(3L);
        assertThat(student.getCourses()).containsExactly(course);
        assertThat(course.getStudents()).containsExactly(student);
    }

    @Test
    void rejectsUnknownStudentOnEnroll() {
        var error = assertThrows(NotFoundException.class, () -> service.enroll(7L, 3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_FOUND);
        verifyNoInteractions(courseRepository, enrollmentService);
    }

    @Test
    void rejectsUnknownCourseOnEnroll() {
        when(studentRepository.findByIdWithCourses(7L)).thenReturn(Optional.of(student));

        var error = assertThrows(NotFoundException.class, () -> service.enroll(7L, 3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("3");
        verifyNoInteractions(enrollmentService);
    }

    @Test
    void rejectsDuplicateEnrollmentWithoutReservingAnotherSeat() {
        givenStudentAndCourse();
        student.addCourse(course);
        when(studentRepository.existsByIdAndCoursesId(7L, 3L)).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.enroll(7L, 3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_ALREADY_ENROLLED);
        verifyNoInteractions(enrollmentService);
    }

    @Test
    void leavesStudentUnenrolledWhenReservationFails() {
        givenStudentAndCourse();
        var full = new CourseFullException(3L);
        doThrow(full).when(enrollmentService).reserveSeat(3L);

        assertThat(assertThrows(CourseFullException.class, () -> service.enroll(7L, 3L))).isSameAs(full);
        assertThat(student.getCourses()).isEmpty();
        assertThat(course.getStudents()).isEmpty();
    }

    @Test
    void unenrollsStudentFromCourse() {
        givenStudentAndCourse();
        student.addCourse(course);
        when(studentRepository.existsByIdAndCoursesId(7L, 3L)).thenReturn(true);

        service.unenroll(7L, 3L);

        assertThat(student.getCourses()).isEmpty();
        assertThat(course.getStudents()).isEmpty();
    }

    @Test
    void rejectsUnknownStudentOnUnenroll() {
        var error = assertThrows(NotFoundException.class, () -> service.unenroll(7L, 3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_FOUND);
        verifyNoInteractions(courseRepository);
    }

    @Test
    void rejectsUnknownCourseOnUnenroll() {
        when(studentRepository.findByIdWithCourses(7L)).thenReturn(Optional.of(student));

        var error = assertThrows(NotFoundException.class, () -> service.unenroll(7L, 3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("3");
    }

    @Test
    void rejectsUnenrollmentWithoutAnExistingEnrollment() {
        givenStudentAndCourse();

        var error = assertThrows(BusinessException.class, () -> service.unenroll(7L, 3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_ENROLLED);
    }

    private void givenStudentAndCourse() {
        when(studentRepository.findByIdWithCourses(7L)).thenReturn(Optional.of(student));
        when(courseRepository.findById(3L)).thenReturn(Optional.of(course));
    }
}
