package az.iktex.organization.structure.testders.request;

import az.iktex.organization.structure.testders.enums.ValidationMessage.Keys;
import jakarta.validation.constraints.NotBlank;

public record RefreshRequest(
        @NotBlank(message = Keys.REQUIRED) String refreshToken
) {
    @Override
    public String toString() {
        return "RefreshRequest[refreshToken=***]";
    }
}
