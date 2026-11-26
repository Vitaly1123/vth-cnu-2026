package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.micronaut.http.client.exceptions.HttpClientResponseException;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.exception.MatchDomainException;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchScore;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerPerformance;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RatingDelta;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RosterId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RankCalculatorClient;
import ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.client.RosterServiceClient;

@Singleton
public class MatchApplicationService {

    private static final Logger log = LoggerFactory.getLogger(MatchApplicationService.class);

    private final MatchRepository matchRepository;
    private final RankCalculatorClient rankClient;
    private final RosterServiceClient rosterClient;

    @Inject
    public MatchApplicationService(
        MatchRepository matchRepository,
        RankCalculatorClient rankClient,
        RosterServiceClient rosterClient
    ) {
        this.matchRepository = matchRepository;
        this.rankClient = rankClient;
        this.rosterClient = rosterClient;
    }

    public MatchSubmissionResult submitMatch(SubmitMatchCommand command, String authToken) {
        // 1. Validate domain Value Objects upfront (fail-fast before any network call)
        RosterId rosterId = new RosterId(command.rosterId());
        PlayerId playerId = new PlayerId(command.playerId());
        MatchScore score = MatchScore.of(command.isWin(), command.roundMargin());
        PlayerPerformance performance = new PlayerPerformance(
            command.kills(),
            command.deaths(),
            command.assists(),
            command.combatScore(),
            command.isAfk()
        );

        // 2. Verify roster status in roster-service (fail-fast)
        verifyRosterIsLocked(rosterId, authToken);

        // 3. Calculate rating via stateless rank-calculator-service
        var rankResponse = rankClient.calculateRating(new RankCalculatorClient.RankCalculationRequest(
            score.isWin(),
            score.roundMargin(),
            performance.kills(),
            performance.deaths(),
            performance.assists(),
            performance.combatScore(),
            performance.isAfk()
        ));
        RatingDelta ratingDelta = new RatingDelta(rankResponse.deltaRR(), rankResponse.tierStatus());
        log.info("Rank calculated for roster {}: deltaRR={}, tierStatus={}",
            rosterId.value(), ratingDelta.deltaRR(), ratingDelta.tierStatus());

        // 4. Construct Match aggregate (validates mapName & all invariants before mutating remote state)
        Match match = Match.record(rosterId, command.mapName(), score, playerId, performance, ratingDelta);

        // 5. Archive roster FIRST (outside DB transaction) to prevent duplicate submissions
        archiveRoster(rosterId, authToken);

        // 6. Persist Match aggregate; compensate via unarchive if DB write fails
        try {
            matchRepository.save(match);
        } catch (Exception e) {
            compensateUnarchive(rosterId, authToken);
            throw new MatchDomainException(
                "MATCH_PERSISTENCE_FAILED",
                "Failed to persist match: " + e.getMessage()
            );
        }

        log.info("Match recorded: matchId={}, rosterId={}", match.getId().value(), rosterId.value());
        return new MatchSubmissionResult(
            match.getId().value(),
            ratingDelta.deltaRR(),
            ratingDelta.tierStatus()
        );
    }

    public List<MatchHistoryEntry> getMatchHistory(PlayerId playerId) {
        return matchRepository.findHistoryByPlayerId(playerId);
    }

    private void verifyRosterIsLocked(RosterId rosterId, String authToken) {
        try {
            var roster = rosterClient.getRoster(rosterId.value(), authToken);
            if ("ARCHIVED".equals(roster.status())) {
                log.warn("Roster {} is ARCHIVED (already submitted), rejecting", rosterId.value());
                throw new MatchDomainException(
                    "MATCH_ALREADY_SUBMITTED",
                    "Match already submitted for roster " + rosterId.value()
                );
            }
            if (!"LOCKED".equals(roster.status())) {
                log.warn("Roster {} is {} (not LOCKED), rejecting", rosterId.value(), roster.status());
                throw new MatchDomainException(
                    "ROSTER_NOT_LOCKED",
                    "Roster must be LOCKED before match submission (current status: " + roster.status() + ")"
                );
            }
        } catch (MatchDomainException e) {
            throw e;
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 404) {
                throw new MatchDomainException(
                    "ROSTER_NOT_FOUND",
                    "Roster not found for roster " + rosterId.value()
                );
            }
            throw new MatchDomainException(
                "ROSTER_VERIFICATION_FAILED",
                "Could not verify roster status for roster " + rosterId.value() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            throw new MatchDomainException(
                "ROSTER_VERIFICATION_FAILED",
                "Could not verify roster status for roster " + rosterId.value() + ": " + e.getMessage()
            );
        }
    }

    private void archiveRoster(RosterId rosterId, String authToken) {
        try {
            rosterClient.archiveRoster(rosterId.value(), authToken);
            log.info("Roster {} archived", rosterId.value());
        } catch (HttpClientResponseException e) {
            if (e.getStatus().getCode() == 409) {
                log.warn("Roster {} already archived (409 race condition)", rosterId.value());
                throw new MatchDomainException(
                    "MATCH_ALREADY_SUBMITTED",
                    "Match already submitted for roster " + rosterId.value()
                );
            }
            log.warn("Failed to archive roster {}: {}", rosterId.value(), e.getMessage());
            throw new MatchDomainException(
                "ROSTER_ARCHIVE_FAILED",
                "Failed to archive roster " + rosterId.value() + ": " + e.getMessage()
            );
        } catch (Exception e) {
            log.warn("Failed to archive roster {}: {}", rosterId.value(), e.getMessage());
            throw new MatchDomainException(
                "ROSTER_ARCHIVE_FAILED",
                "Failed to archive roster " + rosterId.value() + ": " + e.getMessage()
            );
        }
    }

    private void compensateUnarchive(RosterId rosterId, String authToken) {
        try {
            rosterClient.unarchiveRoster(rosterId.value(), authToken);
            log.info("Compensated: roster {} unarchived", rosterId.value());
        } catch (Exception ignored) {
            log.warn("Compensation failed for roster {}: {}", rosterId.value(), ignored.getMessage());
        }
    }
}
