package event;

/** One projectile fired by the player during a recorded run. */
public final class ShotFiredEvent implements GameplayEvent {
    private final String runId;
    private final String eventId;

    public ShotFiredEvent(final String runId, final String eventId) {
        if (runId == null || runId.trim().isEmpty()
                || eventId == null || eventId.trim().isEmpty())
            throw new IllegalArgumentException("runId and eventId are required.");
        this.runId = runId;
        this.eventId = eventId;
    }

    public String getRunId() { return this.runId; }
    public String getEventId() { return this.eventId; }
}
