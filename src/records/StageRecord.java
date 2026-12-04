package records;

/** Immutable, one-based campaign stage summary stored with a completed run. */
public final class StageRecord {
    private final int stageNumber;
    private final long activeDurationMillis;
    private final int shotsFired;
    private final int shotsHit;
    private final int enemiesDefeated;

    public StageRecord(final int stageNumber, final long activeDurationMillis,
            final int shotsFired, final int shotsHit, final int enemiesDefeated) {
        if (stageNumber < 1 || activeDurationMillis < 0 || shotsFired < 0
                || shotsHit < 0 || shotsHit > shotsFired || enemiesDefeated < 0)
            throw new IllegalArgumentException("Invalid stage record.");
        this.stageNumber = stageNumber;
        this.activeDurationMillis = activeDurationMillis;
        this.shotsFired = shotsFired;
        this.shotsHit = shotsHit;
        this.enemiesDefeated = enemiesDefeated;
    }

    public int getStageNumber() { return this.stageNumber; }
    public long getActiveDurationMillis() { return this.activeDurationMillis; }
    public int getShotsFired() { return this.shotsFired; }
    public int getShotsHit() { return this.shotsHit; }
    public int getEnemiesDefeated() { return this.enemiesDefeated; }
    public double getAccuracy() {
        return this.shotsFired == 0 ? 0.0 : (double) this.shotsHit / this.shotsFired;
    }
}
