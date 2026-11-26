package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception;

public class MatchDomainException extends RuntimeException {
    private final String code;

    public MatchDomainException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
