package ua.cdu.edu.fotius.fspm.valorant.analytics.infrastructure.persistence;

import java.util.List;

import org.jdbi.v3.core.Jdbi;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchPlayerRecord;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchResult;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerPerformance;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.RatingDelta;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository.MatchRepository;

@Singleton
public class JdbiMatchRepository implements MatchRepository {

    private final Jdbi jdbi;

    @Inject
    public JdbiMatchRepository(Jdbi jdbi) {
        this.jdbi = jdbi;
    }

    @Override
    public void save(Match match) {
        MatchPlayerRecord record = match.getPlayerRecord();
        PlayerPerformance perf = record.performance();
        RatingDelta delta = record.ratingDelta();

        jdbi.useTransaction(handle -> {
            handle.createUpdate(
                    "INSERT INTO matches (id, roster_id, map_name, result, round_margin) " +
                    "VALUES (:id, :rid, :map, :res, :margin)")
                .bind("id", match.getId().value())
                .bind("rid", match.getRosterId().value())
                .bind("map", match.getMapName())
                .bind("res", match.getScore().result().name())
                .bind("margin", match.getScore().roundMargin())
                .execute();

            handle.createUpdate(
                    "INSERT INTO match_players (id, match_id, player_id, kills, deaths, assists, combat_score, delta_rr, tier_status) " +
                    "VALUES (:id, :mid, :pid, :k, :d, :a, :score, :rr, :tier)")
                .bind("id", record.id())
                .bind("mid", match.getId().value())
                .bind("pid", record.playerId().value())
                .bind("k", perf.kills())
                .bind("d", perf.deaths())
                .bind("a", perf.assists())
                .bind("score", perf.combatScore())
                .bind("rr", delta.deltaRR())
                .bind("tier", delta.tierStatus())
                .execute();
        });
    }

    @Override
    public List<MatchHistoryEntry> findHistoryByPlayerId(PlayerId playerId) {
        return jdbi.withHandle(handle ->
            handle.createQuery(
                    "SELECT m.id, m.map_name, m.result, mp.delta_rr, mp.tier_status " +
                    "FROM matches m JOIN match_players mp ON m.id = mp.match_id " +
                    "WHERE mp.player_id = :pid ORDER BY m.played_at DESC")
                .bind("pid", playerId.value())
                .map((rs, ctx) -> new MatchHistoryEntry(
                    new MatchId(rs.getString("id")),
                    rs.getString("map_name"),
                    MatchResult.valueOf(rs.getString("result")),
                    new RatingDelta(rs.getInt("delta_rr"), rs.getString("tier_status"))
                ))
                .list()
        );
    }
}
