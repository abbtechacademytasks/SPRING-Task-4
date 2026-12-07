package az.iktex.organization.structure.testders.enums;

import lombok.Getter;
import az.iktex.organization.structure.testders.exception.InvalidRequestException;

import java.util.Arrays;
import java.util.Objects;

@Getter
public enum Role {
    ADMIN(1),
    MANAGER(2),
    USER(3);

    private final Integer dbCode;

    Role(Integer dbCode) {
        this.dbCode = dbCode;
    }

    public static Role findByDbCode(Integer dbCode) {
        return Arrays.stream(Role.values())
                .filter(role -> Objects.equals(role.getDbCode(), dbCode))
                .findFirst()
                .orElseThrow(() -> new InvalidRequestException(ErrorCode.TYPE_MISMATCH));
    }
}
