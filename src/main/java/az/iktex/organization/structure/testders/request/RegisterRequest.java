package az.iktex.organization.structure.testders.request;

import az.iktex.organization.structure.testders.enums.ValidationMessage.Keys;
import az.iktex.organization.structure.testders.validation.StrongPassword;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = Keys.REQUIRED)
        @Pattern(regexp = "[a-zA-Z0-9_.]{3,50}", message = Keys.USERNAME_PATTERN)
        String username,
        @NotBlank(message = Keys.REQUIRED)
        @Email(message = Keys.EMAIL)
        @Size(max = 100, message = Keys.SIZE_MAX)
        String email,
        @NotBlank(message = Keys.REQUIRED)
        @StrongPassword String password
) {
    @Override
    public String toString() {
        return "RegisterRequest[username=***, email=***, password=***]";
    }
}
