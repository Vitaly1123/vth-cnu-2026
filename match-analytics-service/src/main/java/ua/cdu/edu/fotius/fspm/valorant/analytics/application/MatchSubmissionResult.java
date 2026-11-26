package ua.cdu.edu.fotius.fspm.valorant.analytics.application;

public record MatchSubmissionResult(
    String matchId,
    int deltaRR,
    String tierStatus
) {}
