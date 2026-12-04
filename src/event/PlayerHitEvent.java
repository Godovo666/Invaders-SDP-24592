package event;

/** One accepted damage event against the player's ship. */
public final class PlayerHitEvent implements GameplayEvent {
    private final String runId;
    private final String eventId;
    private final int damage;

    public PlayerHitEvent(final String runId, final String eventId,
            final int damage) {
        if (runId == null || runId.trim().isEmpty()
                || eventId == null || eventId.trim().isEmpty())
            throw new IllegalArgumentException("runId and eventId are required.");
        if (damage <= 0)
            throw new IllegalArgumentException("damage must be positive.");
        this.runId = runId;
        this.eventId = eventId;
        this.damage = damage;
    }

    public String getRunId() { return this.runId; }
    public String getEventId() { return this.eventId; }
    public int getDamage() { return this.damage; }
}
