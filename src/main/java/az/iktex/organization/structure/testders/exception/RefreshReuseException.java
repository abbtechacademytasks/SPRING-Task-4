package az.iktex.organization.structure.testders.exception;

import az.iktex.organization.structure.testders.enums.ErrorCode;

public class RefreshReuseException extends UnauthorizedException {
    public RefreshReuseException() {
        super(ErrorCode.AUTH_REFRESH_REUSED);
    }
}
