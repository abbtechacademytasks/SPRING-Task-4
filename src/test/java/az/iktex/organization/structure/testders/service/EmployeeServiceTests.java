package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Department;
import az.iktex.organization.structure.testders.entity.Employee;
import az.iktex.organization.structure.testders.enums.AuditStatus;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.AlreadyExistsException;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import az.iktex.organization.structure.testders.exception.NotFoundException;
import az.iktex.organization.structure.testders.mapper.EmployeeMapper;
import az.iktex.organization.structure.testders.repository.DepartmentRepository;
import az.iktex.organization.structure.testders.repository.EmployeeRepository;
import az.iktex.organization.structure.testders.request.EmployeeRequest;
import az.iktex.organization.structure.testders.request.TransferRequest;
import az.iktex.organization.structure.testders.response.EmployeeResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EmployeeServiceTests {

    private final EmployeeRepository employeeRepository = mock(EmployeeRepository.class);
    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final EmployeeMapper mapper = mock(EmployeeMapper.class);
    private final SalaryService salaryService = mock(SalaryService.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final EmployeeService service = new EmployeeService(
            employeeRepository, departmentRepository, mapper, salaryService, auditLogService);

    private final EmployeeRequest request = new EmployeeRequest("Leyla", "Aliyeva", new BigDecimal("2500.00"), 3L);
    private final EmployeeResponse response = new EmployeeResponse(
            7L, request.name(), request.surname(), request.salary(), request.departmentId(), "Engineering");
    private final TransferRequest transferRequest = new TransferRequest(3L, BigDecimal.TEN);
    private final Employee employee = new Employee();
    private final Department department = new Department();

    @Test
    void createsEmployeeInDepartmentAndMapsSavedEntity() {
        Employee saved = new Employee();
        givenDepartment();
        when(mapper.toEntity(request)).thenReturn(employee);
        when(employeeRepository.save(employee)).thenAnswer(invocation -> {
            assertThat(employee.getDepartment()).isSameAs(department);
            assertThat(department.getEmployees()).containsExactly(employee);
            return saved;
        });
        when(mapper.toResponse(saved)).thenReturn(response);

        assertThat(service.create(request)).isEqualTo(response);
    }

    @Test
    void rejectsCreateForUnknownDepartment() {
        var error = assertThrows(NotFoundException.class, () -> service.create(request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("3");
        verifyNoInteractions(employeeRepository, mapper);
    }

    @Test
    void rejectsDuplicateEmployeeOnCreate() {
        givenDepartment();
        when(employeeRepository.existsByNameAndSurnameAndDepartmentId(request.name(), request.surname(), 3L))
                .thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.create(request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_ALREADY_EXISTS);
        assertThat(department.getEmployees()).isEmpty();
        verify(employeeRepository, never()).save(any());
        verifyNoInteractions(mapper);
    }

    @Test
    void retrievesEmployeeWithDepartment() {
        givenEmployee();
        when(mapper.toResponse(employee)).thenReturn(response);

        assertThat(service.getById(7L)).isEqualTo(response);
    }

    @Test
    void rejectsUnknownEmployeeOnRead() {
        var error = assertThrows(NotFoundException.class, () -> service.getById(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_NOT_FOUND);
        assertThat(error.getArgs()).containsExactly("7");
        verifyNoInteractions(mapper);
    }

    @Test
    void listsEmployeesOfExistingDepartment() {
        var employees = List.of(employee);
        when(departmentRepository.existsById(3L)).thenReturn(true);
        when(employeeRepository.findAllByDepartmentIdWithDepartment(3L)).thenReturn(employees);
        when(mapper.toResponseList(employees)).thenReturn(List.of(response));

        assertThat(service.getByDepartment(3L)).containsExactly(response);
    }

    @Test
    void rejectsEmployeeListingForUnknownDepartment() {
        var error = assertThrows(NotFoundException.class, () -> service.getByDepartment(3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        verifyNoInteractions(employeeRepository, mapper);
    }

    @Test
    void deletesExistingEmployee() {
        when(employeeRepository.findById(7L)).thenReturn(Optional.of(employee));

        service.delete(7L);

        verify(employeeRepository).delete(employee);
    }

    @Test
    void rejectsUnknownEmployeeOnDelete() {
        var error = assertThrows(NotFoundException.class, () -> service.delete(7L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_NOT_FOUND);
        verify(employeeRepository, never()).delete(any());
    }

    @Test
    void updatesEmployeeAndAssignsRequestedDepartment() {
        employee.setDepartment(new Department());
        givenEmployee();
        givenDepartment();
        when(mapper.toResponse(employee)).thenReturn(response);

        assertThat(service.update(7L, request)).isEqualTo(response);
        verify(employeeRepository).existsByNameAndSurnameAndDepartmentIdAndIdNot(request.name(), request.surname(), 3L, 7L);
        verify(mapper).updateEntity(request, employee);
        assertThat(employee.getDepartment()).isSameAs(department);
    }

    @Test
    void rejectsUnknownEmployeeOnUpdate() {
        var error = assertThrows(NotFoundException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_NOT_FOUND);
        verifyNoInteractions(departmentRepository, mapper);
    }

    @Test
    void rejectsUnknownDepartmentOnUpdate() {
        givenEmployee();

        var error = assertThrows(NotFoundException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        assertThat(employee.getDepartment()).isNull();
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsUpdateThatDuplicatesAnotherEmployee() {
        givenEmployee();
        givenDepartment();
        when(employeeRepository.existsByNameAndSurnameAndDepartmentIdAndIdNot(request.name(), request.surname(), 3L, 7L))
                .thenReturn(true);

        var error = assertThrows(AlreadyExistsException.class, () -> service.update(7L, request));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_ALREADY_EXISTS);
        assertThat(employee.getDepartment()).isNull();
        verifyNoInteractions(mapper);
    }

    @Test
    void acceptsSalaryRangeWithEqualBounds() {
        BigDecimal salary = request.salary();
        var employees = List.of(employee);
        when(employeeRepository.findAllBySalaryBetween(salary, salary)).thenReturn(employees);
        when(mapper.toResponseList(employees)).thenReturn(List.of(response));

        assertThat(service.getBySalaryRange(salary, salary)).containsExactly(response);
    }

    @Test
    void rejectsSalaryRangeWithLowerMaximum() {
        var error = assertThrows(InvalidRequestException.class,
                () -> service.getBySalaryRange(BigDecimal.TEN, BigDecimal.ONE));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_SALARY_RANGE);
        verifyNoInteractions(employeeRepository, mapper);
    }

    @Test
    void returnsAverageSalaryInExistingDepartment() {
        when(departmentRepository.existsById(3L)).thenReturn(true);
        when(employeeRepository.findAverageSalaryByDepartmentId(3L)).thenReturn(2450.25);

        assertThat(service.getAverageSalary(3L)).isEqualTo(2450.25);
    }

    @Test
    void returnsZeroAverageSalaryWhenDepartmentHasNoSalaries() {
        when(departmentRepository.existsById(3L)).thenReturn(true);
        when(employeeRepository.findAverageSalaryByDepartmentId(3L)).thenReturn(null);

        assertThat(service.getAverageSalary(3L)).isEqualTo(0.0);
    }

    @Test
    void rejectsAverageSalaryForUnknownDepartment() {
        var error = assertThrows(NotFoundException.class, () -> service.getAverageSalary(3L));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        verifyNoInteractions(employeeRepository);
    }

    @Test
    void transfersEmployeeAndAuditsSuccessAfterSalaryRaise() {
        employee.setDepartment(new Department());
        givenEmployee();
        givenDepartment();
        when(mapper.toResponse(employee)).thenReturn(response);

        assertThat(service.transfer(7L, transferRequest)).isEqualTo(response);

        assertThat(employee.getDepartment()).isSameAs(department);
        var order = inOrder(salaryService, auditLogService, mapper);
        order.verify(salaryService).raise(employee, transferRequest.raisePercent());
        order.verify(auditLogService).log(
                "TRANSFER", "Employee", 7L, AuditStatus.SUCCESS, "Employee transferred and salary increased");
        order.verify(mapper).toResponse(employee);
    }

    @Test
    void recordsFailedTransferAndRethrowsSalaryFailure() {
        givenEmployee();
        givenDepartment();
        var failure = new IllegalStateException("Salary raise failed");
        doThrow(failure).when(salaryService).raise(employee, transferRequest.raisePercent());

        assertThat(assertThrows(IllegalStateException.class, () -> service.transfer(7L, transferRequest)))
                .isSameAs(failure);

        verify(auditLogService).log("TRANSFER", "Employee", 7L, AuditStatus.FAILED, failure.getMessage());
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsTransferWithoutDepartmentId() {
        var error = assertThrows(InvalidRequestException.class,
                () -> service.transfer(7L, new TransferRequest(null, BigDecimal.TEN)));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.MISSING_PARAMETER);
        verifyNoInteractions(employeeRepository, departmentRepository, salaryService, auditLogService, mapper);
    }

    @Test
    void rejectsTransferForUnknownEmployee() {
        var error = assertThrows(NotFoundException.class, () -> service.transfer(7L, transferRequest));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_NOT_FOUND);
        verifyNoInteractions(departmentRepository, salaryService, auditLogService, mapper);
    }

    @Test
    void rejectsTransferToUnknownDepartment() {
        givenEmployee();

        var error = assertThrows(NotFoundException.class, () -> service.transfer(7L, transferRequest));

        assertThat(error.getErrorCode()).isEqualTo(ErrorCode.DEPARTMENT_NOT_FOUND);
        assertThat(employee.getDepartment()).isNull();
        verifyNoInteractions(salaryService, auditLogService, mapper);
    }

    private void givenEmployee() {
        when(employeeRepository.findByIdWithDepartment(7L)).thenReturn(Optional.of(employee));
    }

    private void givenDepartment() {
        when(departmentRepository.findById(3L)).thenReturn(Optional.of(department));
    }
}
