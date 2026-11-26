package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;

public record PlayerId(String value) {
    public PlayerId {
        if (value == null || value.isBlank()) {
            throw new MatchDomainException("INVALID_PLAYER_ID", "PlayerId cannot be null or blank");
        }
        value = value.trim();
    }
}
