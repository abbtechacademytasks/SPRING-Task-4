package az.iktex.organization.structure.testders.request;

import az.iktex.organization.structure.testders.enums.ValidationMessage.Keys;
import az.iktex.organization.structure.testders.validation.StrongPassword;
import jakarta.validation.constraints.NotBlank;

public record ChangePasswordRequest(
        @NotBlank(message = Keys.REQUIRED) String oldPassword,
        @NotBlank(message = Keys.REQUIRED) @StrongPassword String newPassword
) {
    @Override
    public String toString() {
        return "ChangePasswordRequest[oldPassword=***, newPassword=***]";
    }
}
