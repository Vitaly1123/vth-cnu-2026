package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import java.util.Objects;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;

public class Match {
    public static final int MAX_MAP_NAME_LENGTH = 30;

    private final MatchId id;
    private final RosterId rosterId;
    private final String mapName;
    private final MatchScore score;
    private final MatchPlayerRecord playerRecord;

    public Match(
        MatchId id,
        RosterId rosterId,
        String mapName,
        MatchScore score,
        MatchPlayerRecord playerRecord
    ) {
        if (mapName == null || mapName.isBlank()) {
            throw new MatchDomainException("INVALID_MAP_NAME", "Map name is required");
        }
        String trimmedMap = mapName.trim();
        if (trimmedMap.length() > MAX_MAP_NAME_LENGTH) {
            throw new MatchDomainException(
                "INVALID_MAP_NAME",
                "Map name cannot exceed " + MAX_MAP_NAME_LENGTH + " characters"
            );
        }
        this.id = Objects.requireNonNull(id, "MatchId cannot be null");
        this.rosterId = Objects.requireNonNull(rosterId, "RosterId cannot be null");
        this.mapName = trimmedMap;
        this.score = Objects.requireNonNull(score, "MatchScore cannot be null");
        this.playerRecord = Objects.requireNonNull(playerRecord, "MatchPlayerRecord cannot be null");
    }

    public static Match record(
        RosterId rosterId,
        String mapName,
        MatchScore score,
        PlayerId playerId,
        PlayerPerformance performance,
        RatingDelta ratingDelta
    ) {
        MatchPlayerRecord record = MatchPlayerRecord.create(playerId, performance, ratingDelta);
        return new Match(MatchId.generate(), rosterId, mapName, score, record);
    }

    public MatchId getId() { return id; }
    public RosterId getRosterId() { return rosterId; }
    public String getMapName() { return mapName; }
    public MatchScore getScore() { return score; }
    public MatchPlayerRecord getPlayerRecord() { return playerRecord; }
}
