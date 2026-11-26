package ua.cdu.edu.fotius.fspm.valorant.analytics.domain.repository;

import java.util.List;

import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.Match;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.MatchHistoryEntry;
import ua.cdu.edu.fotius.fspm.valorant.analytics.domain.model.PlayerId;

public interface MatchRepository {
    void save(Match match);

    List<MatchHistoryEntry> findHistoryByPlayerId(PlayerId playerId);
}
