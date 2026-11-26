package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model;

import java.util.Objects;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;

public record MatchScore(MatchResult result, int roundMargin) {
    public static final int MIN_ROUND_MARGIN = 1;
    public static final int MAX_ROUND_MARGIN = 13;

    public MatchScore {
        Objects.requireNonNull(result, "MatchResult cannot be null");
        if (roundMargin < MIN_ROUND_MARGIN || roundMargin > MAX_ROUND_MARGIN) {
            throw new MatchDomainException(
                "INVALID_ROUND_MARGIN",
                "Round margin must be between " + MIN_ROUND_MARGIN + " and " + MAX_ROUND_MARGIN
            );
        }
    }

    public static MatchScore of(boolean isWin, int roundMargin) {
        return new MatchScore(MatchResult.fromWin(isWin), roundMargin);
    }

    public boolean isWin() {
        return result.isWin();
    }
}
