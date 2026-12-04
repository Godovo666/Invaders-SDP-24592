package event;

/** A player projectile that left the play area without hitting a target. */
public final class BulletMissedEvent implements GameplayEvent {
    private final String runId;
    private final String eventId;

    public BulletMissedEvent(final String runId, final String eventId) {
        if (runId == null || runId.trim().isEmpty()
                || eventId == null || eventId.trim().isEmpty())
            throw new IllegalArgumentException("runId and eventId are required.");
        this.runId = runId;
        this.eventId = eventId;
    }

    public String getRunId() { return this.runId; }
    public String getEventId() { return this.eventId; }
}
