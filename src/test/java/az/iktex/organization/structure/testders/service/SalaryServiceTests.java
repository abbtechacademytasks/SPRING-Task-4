package az.iktex.organization.structure.testders.service;

import az.iktex.organization.structure.testders.entity.Employee;
import az.iktex.organization.structure.testders.enums.ErrorCode;
import az.iktex.organization.structure.testders.exception.BusinessException;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.*;

class SalaryServiceTests {
    private final SalaryService service = new SalaryService();
    private final Employee employee = new Employee();

    @Test
    void roundsHalfUpToTwoDecimalPlaces() {
        employee.setSalary(new BigDecimal("1000.10"));

        service.raise(employee, new BigDecimal("5"));

        assertThat(employee.getSalary()).isEqualTo(new BigDecimal("1050.11"));
    }

    @Test
    void allowsAnExactSalaryOfTenThousand() {
        employee.setSalary(new BigDecimal("8000.00"));

        service.raise(employee, new BigDecimal("25"));

        assertThat(employee.getSalary()).isEqualTo(new BigDecimal("10000.00"));
    }

    @Test
    void rejectsRaisesAboveTheLimitWithoutChangingSalary() {
        employee.setSalary(new BigDecimal("8000.00"));

        assertThatThrownBy(() -> service.raise(employee, new BigDecimal("26")))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.EMPLOYEE_SALARY_LIMIT));
        assertThat(employee.getSalary()).isEqualByComparingTo("8000.00");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-2"})
    void rejectsMissingOrNonPositivePercentages(String amount) {
        employee.setSalary(BigDecimal.TEN);
        BigDecimal percent = amount == null ? null : new BigDecimal(amount);

        assertThatThrownBy(() -> service.raise(employee, percent))
                .isInstanceOfSatisfying(InvalidRequestException.class,
                        error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INVALID_RAISE_PERCENT));
        assertThat(employee.getSalary()).isEqualTo(BigDecimal.TEN);
    }
}
