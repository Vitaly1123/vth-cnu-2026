package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;

public record PlayerPerformance(
    int kills,
    int deaths,
    int assists,
    int combatScore,
    boolean isAfk
) {
    public static final int MAX_STAT_VALUE = 100;
    public static final int MAX_COMBAT_SCORE = 1000;

    public PlayerPerformance {
        if (kills < 0 || deaths < 0 || assists < 0 || combatScore < 0) {
            throw new MatchDomainException(
                "INVALID_PLAYER_STATS",
                "Player match statistics (kills, deaths, assists, combatScore) cannot be negative"
            );
        }
        if (kills > MAX_STAT_VALUE || deaths > MAX_STAT_VALUE || assists > MAX_STAT_VALUE) {
            throw new MatchDomainException(
                "INVALID_PLAYER_STATS",
                "Kills, deaths, and assists cannot exceed " + MAX_STAT_VALUE
            );
        }
        if (combatScore > MAX_COMBAT_SCORE) {
            throw new MatchDomainException(
                "INVALID_COMBAT_SCORE",
                "Combat score cannot exceed " + MAX_COMBAT_SCORE
            );
        }
    }

    public double kdRatio() {
        return deaths == 0 ? kills : (double) kills / deaths;
    }
}
