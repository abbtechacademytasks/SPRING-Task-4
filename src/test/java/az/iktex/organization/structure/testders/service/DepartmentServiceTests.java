package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Department;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.BusinessException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.mapper.DepartmentMapper;
import az.iktex.organization.structure.testders.repository.DepartmentRepository;
import az.iktex.organization.structure.testders.request.DepartmentRequest;
import az.iktex.organization.structure.testders.response.DepartmentResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DepartmentServiceTests {

    private final DepartmentRepository repository = mock(DepartmentRepository.class);
    private final DepartmentMapper mapper = mock(DepartmentMapper.class);
    private final DepartmentService service = new DepartmentService(repository, mapper);

    private final DepartmentRequest request = new DepartmentRequest("Engineering", "Baku", null);
    private final Department department = new Department();
    private final DepartmentResponse response = new DepartmentResponse(7L, "Engineering", "Baku", null, List.of());

    @Test
    void createsDepartmentAndMapsSavedEntity() {
        Department saved = new Department();
        when(mapper.toEntity(request)).thenReturn(department);
        when(repository.save(department)).thenReturn(saved);
        when(mapper.toResponse(saved)).thenReturn(response);

        assertThat(service.create(request)).isEqualTo(response);
    }

    @Test
    void rejectsDuplicateNameOnCreate() {
        when(repository.existsByName(request.name())).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.create(request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_ALREADY_EXISTS);
        verifyNoInteractions(mapper);
        verify(repository, never()).save(any());
    }

    @Test
    void retrievesDepartmentDetailsWithEmployees() {
        when(repository.findByIdWithEmployees(7L)).thenReturn(Optional.of(department));
        when(mapper.toDetailResponse(department)).thenReturn(response);

        assertThat(service.getById(7L)).isEqualTo(response);
    }

    @Test
    void rejectsUnknownDepartmentOnRead() {
        var error = assertThrows(NotFoundException.class, () -> service.getById(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("7");
        verifyNoInteractions(mapper);
    }

    @Test
    void listsAllDepartments() {
        var departments = List.of(department);
        when(repository.findAll()).thenReturn(departments);
        when(mapper.toResponseList(departments)).thenReturn(List.of(response));

        assertThat(service.getAll()).containsExactly(response);
    }

    @Test
    void listsOnlyDepartmentsWithoutEmployees() {
        var departments = List.of(department);
        when(repository.findAllWithoutEmployees()).thenReturn(departments);
        when(mapper.toResponseList(departments)).thenReturn(List.of(response));

        assertThat(service.getAllWithoutEmployees()).containsExactly(response);
    }

    @Test
    void updatesExistingDepartment() {
        when(repository.findById(7L)).thenReturn(Optional.of(department));
        when(mapper.toResponse(department)).thenReturn(response);

        assertThat(service.update(7L, request)).isEqualTo(response);
        verify(repository).existsByNameAndIdNot(request.name(), 7L);
        verify(mapper).updateEntity(request, department);
    }

    @Test
    void rejectsUnknownDepartmentOnUpdate() {
        var error = assertThrows(NotFoundException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsNameUsedByAnotherDepartmentOnUpdate() {
        when(repository.findById(7L)).thenReturn(Optional.of(department));
        when(repository.existsByNameAndIdNot(request.name(), 7L)).thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NAME_USED);
        verifyNoInteractions(mapper);
    }

    @Test
    void deletesDepartmentWithoutEmployees() {
        when(repository.findById(7L)).thenReturn(Optional.of(department));

        service.delete(7L);

        verify(repository).delete(department);
    }

    @Test
    void rejectsUnknownDepartmentOnDelete() {
        var error = assertThrows(NotFoundException.class, () -> service.delete(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        verify(repository, never()).delete(any());
    }

    @Test
    void refusesToDeleteDepartmentWithEmployees() {
        when(repository.findById(7L)).thenReturn(Optional.of(department));
        when(repository.hasEmployees(7L)).thenReturn(true);

        var error = assertThrows(BusinessException.class, () -> service.delete(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_HAS_EMPLOYEES);
        verify(repository, never()).delete(any());
    }
}
