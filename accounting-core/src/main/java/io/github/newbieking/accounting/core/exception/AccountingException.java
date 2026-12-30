package io.github.newbieking.accounting.core.exception;

public class AccountingException extends RuntimeException {

    private final AccountingErrorCode errorCode;

    public AccountingException(AccountingErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public AccountingException(AccountingErrorCode errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public AccountingErrorCode getErrorCode() {
        return errorCode;
    }
}
