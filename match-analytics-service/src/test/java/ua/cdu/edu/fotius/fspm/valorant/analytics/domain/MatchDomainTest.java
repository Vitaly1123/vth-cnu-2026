package ua.cdu.edu.fotius.fspm.valorant.analytics.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.*;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Pure Domain Unit Tests: Match Aggregate & Value Objects")
class MatchDomainTest {

    @Test
    @DisplayName("GIVEN MatchScore WHEN roundMargin is outside 1..13 THEN throws INVALID_ROUND_MARGIN")
    void shouldRejectInvalidRoundMargin() {
        MatchDomainException exZero = assertThrows(MatchDomainException.class, () -> MatchScore.of(true, 0));
        assertEquals("INVALID_ROUND_MARGIN", exZero.getCode());

        MatchDomainException exHigh = assertThrows(MatchDomainException.class, () -> MatchScore.of(false, 14));
        assertEquals("INVALID_ROUND_MARGIN", exHigh.getCode());
    }

    @Test
    @DisplayName("GIVEN PlayerPerformance WHEN stats are negative THEN throws INVALID_PLAYER_STATS")
    void shouldRejectNegativeStats() {
        MatchDomainException ex = assertThrows(
            MatchDomainException.class,
            () -> new PlayerPerformance(-1, 5, 3, 250, false)
        );
        assertEquals("INVALID_PLAYER_STATS", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN PlayerPerformance WHEN combatScore exceeds 1000 THEN throws INVALID_COMBAT_SCORE")
    void shouldRejectExcessiveCombatScore() {
        MatchDomainException ex = assertThrows(
            MatchDomainException.class,
            () -> new PlayerPerformance(20, 10, 5, 1001, false)
        );
        assertEquals("INVALID_COMBAT_SCORE", ex.getCode());
    }

    @Test
    @DisplayName("GIVEN valid inputs WHEN Match.record is called THEN creates consistent Match aggregate")
    void shouldRecordValidMatchAggregate() {
        Match match = Match.record(
            new RosterId("r-101"),
            " Ascent ",
            MatchScore.of(true, 5),
            new PlayerId("p-001"),
            new PlayerPerformance(22, 12, 5, 310, false),
            new RatingDelta(25, "PROMOTED")
        );

        assertNotNull(match.getId());
        assertEquals("r-101", match.getRosterId().value());
        assertEquals("Ascent", match.getMapName());
        assertEquals(MatchResult.WIN, match.getScore().result());
        assertEquals(5, match.getScore().roundMargin());
        assertEquals("p-001", match.getPlayerRecord().playerId().value());
        assertEquals(25, match.getPlayerRecord().ratingDelta().deltaRR());
        assertEquals("PROMOTED", match.getPlayerRecord().ratingDelta().tierStatus());
    }

    @Test
    @DisplayName("GIVEN blank mapName WHEN creating Match THEN throws INVALID_MAP_NAME")
    void shouldRejectBlankMapName() {
        MatchDomainException ex = assertThrows(
            MatchDomainException.class,
            () -> Match.record(
                new RosterId("r-101"),
                "   ",
                MatchScore.of(true, 5),
                new PlayerId("p-001"),
                new PlayerPerformance(10, 10, 2, 200, false),
                new RatingDelta(15, "MAINTAINED")
            )
        );
        assertEquals("INVALID_MAP_NAME", ex.getCode());
    }
}
