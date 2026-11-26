package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;

public record RosterId(String value) {
    public RosterId {
        if (value == null || value.isBlank()) {
            throw new MatchDomainException("INVALID_ROSTER_ID", "RosterId cannot be null or blank");
        }
        value = value.trim();
    }
}
