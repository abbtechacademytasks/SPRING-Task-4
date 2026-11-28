package az.iktex.organization.structure.testders.request;

import az.iktex.organization.structure.testders.enums.ValidationMessage.Keys;
import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank(message = Keys.REQUIRED) String login,
        @NotBlank(message = Keys.REQUIRED) String password
) {
    @Override
    public String toString() {
        return "LoginRequest[login=***, password=***]";
    }
}
