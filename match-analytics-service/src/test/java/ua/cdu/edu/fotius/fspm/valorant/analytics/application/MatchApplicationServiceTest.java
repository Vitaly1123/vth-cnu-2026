package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RatingDelta;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@DisplayName("Application Layer Unit Tests: MatchApplicationService")
class MatchApplicationServiceTest {

    private MatchRepository matchRepository;
    private RankCalculatorClient rankClient;
    private RosterServiceClient rosterClient;
    private MatchApplicationService service;

    @BeforeEach
    void setUp() {
        matchRepository = Mockito.mock(MatchRepository.class);
        rankClient = Mockito.mock(RankCalculatorClient.class);
        rosterClient = Mockito.mock(RosterServiceClient.class);
        service = new MatchApplicationService(matchRepository, rankClient, rosterClient);
    }

    @Test
    @DisplayName("GIVEN LOCKED roster WHEN submitMatch THEN calculates rating, archives roster, and persists match")
    void shouldOrchestrateHappyPath() {
        when(rosterClient.getRoster("r-101", "Bearer token"))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "LOCKED", null, null));
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(25, "PROMOTED"));

        var command = new SubmitMatchCommand("r-101", "p-001", "Ascent", true, 5, 22, 12, 5, 310, false);
        MatchSubmissionResult result = service.submitMatch(command, "Bearer token");

        assertNotNull(result.matchId());
        assertEquals(25, result.deltaRR());
        assertEquals("PROMOTED", result.tierStatus());

        var order = inOrder(rosterClient, rankClient, matchRepository);
        order.verify(rosterClient).getRoster("r-101", "Bearer token");
        order.verify(rankClient).calculateRating(any());
        order.verify(rosterClient).archiveRoster("r-101", "Bearer token");
        order.verify(matchRepository).save(any(Match.class));
        verify(rosterClient, never()).unarchiveRoster(any(), any());
    }

    @Test
    @DisplayName("GIVEN repository fails on save WHEN submitMatch THEN compensates by unarchiving roster")
    void shouldCompensateWithUnarchiveWhenPersistenceFails() {
        when(rosterClient.getRoster("r-101", "Bearer token"))
            .thenReturn(new RosterServiceClient.RosterResponse("r-101", "p-001", "Ascent", "LOCKED", null, null));
        when(rankClient.calculateRating(any()))
            .thenReturn(new RankCalculatorClient.RankCalculationResponse(20, "MAINTAINED"));
        doThrow(new RuntimeException("DB connection lost")).when(matchRepository).save(any(Match.class));

        var command = new SubmitMatchCommand("r-101", "p-001", "Ascent", true, 5, 22, 12, 5, 310, false);
        MatchDomainException ex = assertThrows(
            MatchDomainException.class,
            () -> service.submitMatch(command, "Bearer token")
        );

        assertEquals("MATCH_PERSISTENCE_FAILED", ex.getCode());
        verify(rosterClient).unarchiveRoster(eq("r-101"), eq("Bearer token"));
    }

    @Test
    @DisplayName("GIVEN invalid roundMargin WHEN submitMatch THEN fails fast before calling external services")
    void shouldFailFastOnInvalidDomainStats() {
        var command = new SubmitMatchCommand("r-101", "p-001", "Ascent", true, 99, 22, 12, 5, 310, false);
        MatchDomainException ex = assertThrows(
            MatchDomainException.class,
            () -> service.submitMatch(command, "Bearer token")
        );

        assertEquals("INVALID_ROUND_MARGIN", ex.getCode());
        verifyNoInteractions(rosterClient, rankClient, matchRepository);
    }

    @Test
    @DisplayName("GIVEN player history request WHEN getMatchHistory THEN delegates to MatchRepository")
    void shouldDelegateHistoryQueryToRepository() {
        var entry = new MatchHistoryEntry(new MatchId("m-1"), "Ascent", MatchResult.WIN, new RatingDelta(25, "PROMOTED"));
        when(matchRepository.findHistoryByPlayerId(new PlayerId("p-001"))).thenReturn(List.of(entry));

        var result = service.getMatchHistory(new PlayerId("p-001"));

        assertEquals(1, result.size());
        assertEquals("m-1", result.getFirst().matchId().value());
    }
}
