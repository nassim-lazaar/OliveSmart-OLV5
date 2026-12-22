package ma.emsi.olivesmart.common.exception;

public class BusinessRuleException extends RuntimeException {
    private final int httpStatus;

    public BusinessRuleException(String message) {
        this(message, 400);
    }

    public BusinessRuleException(String message, int httpStatus) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
