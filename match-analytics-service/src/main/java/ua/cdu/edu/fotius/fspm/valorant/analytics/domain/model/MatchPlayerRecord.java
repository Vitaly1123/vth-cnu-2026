package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import java.util.Objects;
import java.util.UUID;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;

public record MatchPlayerRecord(
    String id,
    PlayerId playerId,
    PlayerPerformance performance,
    RatingDelta ratingDelta
) {
    public MatchPlayerRecord {
        if (id == null || id.isBlank()) {
            throw new MatchDomainException("INVALID_RECORD_ID", "MatchPlayerRecord id cannot be null or blank");
        }
        Objects.requireNonNull(playerId, "PlayerId cannot be null");
        Objects.requireNonNull(performance, "PlayerPerformance cannot be null");
        Objects.requireNonNull(ratingDelta, "RatingDelta cannot be null");
        id = id.trim();
    }

    public static MatchPlayerRecord create(
        PlayerId playerId,
        PlayerPerformance performance,
        RatingDelta ratingDelta
    ) {
        return new MatchPlayerRecord(UUID.randomUUID().toString(), playerId, performance, ratingDelta);
    }
}
