package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Course;
import az.iktex.organization.structure.testders.entity.Student;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.mapper.CourseMapper;
import az.iktex.organization.structure.testders.mapper.StudentMapper;
import az.iktex.organization.structure.testders.repository.CourseRepository;
import az.iktex.organization.structure.testders.repository.StudentRepository;
import az.iktex.organization.structure.testders.request.CourseRequest;
import az.iktex.organization.structure.testders.response.CourseResponse;
import az.iktex.organization.structure.testders.response.StudentResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CourseServiceTests {

    private final CourseRepository courseRepository = mock(CourseRepository.class);
    private final StudentRepository studentRepository = mock(StudentRepository.class);
    private final CourseMapper courseMapper = mock(CourseMapper.class);
    private final StudentMapper studentMapper = mock(StudentMapper.class);
    private final CourseService service = new CourseService(courseRepository, studentRepository, courseMapper, studentMapper);

    private final CourseRequest request = new CourseRequest("Databases", 4, "Narmin");
    private final CourseResponse response = new CourseResponse(3L, "Databases", 4, "Narmin");
    private final Course course = new Course();

    @Test
    void createsCourseAndMapsSavedEntity() {
        Course saved = new Course();
        when(courseMapper.toEntity(request)).thenReturn(course);
        when(courseRepository.save(course)).thenReturn(saved);
        when(courseMapper.toResponse(saved)).thenReturn(response);

        assertThat(service.create(request)).isEqualTo(response);
    }

    @Test
    void rejectsDuplicateTitleOnCreate() {
        when(courseRepository.existsByTitle(request.title())).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.create(request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_ALREADY_EXISTS);
        verifyNoInteractions(courseMapper);
        verify(courseRepository, never()).save(any());
    }

    @Test
    void retrievesExistingCourse() {
        when(courseRepository.findById(3L)).thenReturn(Optional.of(course));
        when(courseMapper.toResponse(course)).thenReturn(response);

        assertThat(service.getById(3L)).isEqualTo(response);
    }

    @Test
    void rejectsUnknownCourseOnRead() {
        var error = assertThrows(NotFoundException.class, () -> service.getById(3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("3");
        verifyNoInteractions(courseMapper);
    }

    @Test
    void listsAllCourses() {
        var courses = List.of(course);
        when(courseRepository.findAll()).thenReturn(courses);
        when(courseMapper.toResponseList(courses)).thenReturn(List.of(response));

        assertThat(service.getAll()).containsExactly(response);
    }

    @Test
    void listsCoursesForExistingStudent() {
        var courses = List.of(course);
        when(studentRepository.existsById(7L)).thenReturn(true);
        when(courseRepository.findAllByStudentId(7L)).thenReturn(courses);
        when(courseMapper.toResponseList(courses)).thenReturn(List.of(response));

        assertThat(service.getByStudent(7L)).containsExactly(response);
    }

    @Test
    void rejectsCourseListingForUnknownStudent() {
        var error = assertThrows(NotFoundException.class, () -> service.getByStudent(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.STUDENT_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("7");
        verifyNoInteractions(courseRepository, courseMapper);
    }

    @Test
    void listsEnrolledStudents() {
        Student student = new Student();
        student.addCourse(course);
        var studentResponse = new StudentResponse(7L, "Leyla", "Aliyeva", 20, Set.of());
        when(courseRepository.findByIdWithStudents(3L)).thenReturn(Optional.of(course));
        when(studentMapper.toResponseList(List.of(student))).thenReturn(List.of(studentResponse));

        assertThat(service.getStudents(3L)).containsExactly(studentResponse);
    }

    @Test
    void rejectsStudentListingForUnknownCourse() {
        var error = assertThrows(NotFoundException.class, () -> service.getStudents(3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        verifyNoInteractions(studentMapper);
    }

    @Test
    void returnsStudentCountForExistingCourse() {
        when(courseRepository.existsById(3L)).thenReturn(true);
        when(courseRepository.countStudentsByCourseId(3L)).thenReturn(5);

        assertThat(service.getStudentCount(3L)).isEqualTo(5);
    }

    @Test
    void rejectsStudentCountForUnknownCourse() {
        var error = assertThrows(NotFoundException.class, () -> service.getStudentCount(3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        verify(courseRepository, never()).countStudentsByCourseId(3L);
    }

    @Test
    void updatesExistingCourse() {
        when(courseRepository.findById(3L)).thenReturn(Optional.of(course));
        when(courseMapper.toResponse(course)).thenReturn(response);

        assertThat(service.update(3L, request)).isEqualTo(response);
        verify(courseRepository).existsByTitleAndIdNot(request.title(), 3L);
        verify(courseMapper).updateEntity(request, course);
    }

    @Test
    void rejectsUnknownCourseOnUpdate() {
        var error = assertThrows(NotFoundException.class, () -> service.update(3L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        verifyNoInteractions(courseMapper);
    }

    @Test
    void rejectsTitleUsedByAnotherCourseOnUpdate() {
        when(courseRepository.findById(3L)).thenReturn(Optional.of(course));
        when(courseRepository.existsByTitleAndIdNot(request.title(), 3L)).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.update(3L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_TITLE_USED);
        verifyNoInteractions(courseMapper);
    }

    @Test
    void detachesAllEnrolledStudentsBeforeDeletingCourse() {
        Student firstStudent = new Student();
        Student secondStudent = new Student();
        firstStudent.addCourse(course);
        secondStudent.addCourse(course);
        when(courseRepository.findByIdWithStudents(3L)).thenReturn(Optional.of(course));
        doAnswer(invocation -> {
            assertThat(course.getStudents()).isEmpty();
            assertThat(firstStudent.getCourses()).isEmpty();
            assertThat(secondStudent.getCourses()).isEmpty();
            return null;
        }).when(courseRepository).delete(course);

        service.delete(3L);

        verify(courseRepository).delete(course);
    }

    @Test
    void rejectsUnknownCourseOnDelete() {
        var error = assertThrows(NotFoundException.class, () -> service.delete(3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COURSE_NOT_FOUND);
        verify(courseRepository, never()).delete(any());
    }
}
