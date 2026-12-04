package event;

import java.util.UUID;

/**
 * Published once when a campaign stage is cleared.
 * Difficulty uses the GameplayConfig values: EASY = 0, NORMAL = 1, HARD = 2.
 */

public final class LevelCompletedEvent implements GameplayEvent {
    private final int LevelId;
    private final int difficulty;
    private final String runId;
    private final String eventId;

    public LevelCompletedEvent(final int LevelId, final int difficulty) {
        this(null, UUID.randomUUID().toString(), LevelId, difficulty);
    }

    /** Carries stable run and event identities for redelivery-safe consumers. */
    public LevelCompletedEvent(final String runId, final String eventId,
            final int LevelId, final int difficulty) {
        if (LevelId < 1)
            throw new IllegalArgumentException("levelId must be 1 or greater.");
        if (difficulty < 0 || difficulty > 2)
            throw new IllegalArgumentException("difficulty must be 0, 1, or 2.");
        if (eventId == null || eventId.trim().isEmpty())
            throw new IllegalArgumentException("eventId is required.");
        this.LevelId = LevelId;
        this.difficulty = difficulty;
        this.runId = runId;
        this.eventId = eventId;
    }
    /** @return 1-based campaign stage number that was completed. */
    public int getLevelId() {
        return this.LevelId;
    }

    /** @return Difficulty applied to the completed attempt. */
    public int getDifficulty() {
        return this.difficulty;
    }

    public String getRunId() { return this.runId; }

    public String getEventId() { return this.eventId; }
}
