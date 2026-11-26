package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import java.util.Objects;

public record MatchHistoryEntry(
    MatchId matchId,
    String mapName,
    MatchResult result,
    RatingDelta ratingDelta
) {
    public MatchHistoryEntry {
        Objects.requireNonNull(matchId, "MatchId cannot be null");
        Objects.requireNonNull(mapName, "MapName cannot be null");
        Objects.requireNonNull(result, "MatchResult cannot be null");
        Objects.requireNonNull(ratingDelta, "RatingDelta cannot be null");
    }
}
