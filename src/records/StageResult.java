package records;

/**
 * Results of one cleared Campaign stage, stored with a run in profile version 2
 * and reserved for the per-stage run report (3.10).
 */
public final class StageResult {
    private final int level;
    private final long activeMillis;
    private final int shotsFired;
    private final int shotsHit;
    private final int enemiesDefeated;

    public StageResult(final int level, final long activeMillis, final int shotsFired,
            final int shotsHit, final int enemiesDefeated) {
        if (level < 1)
            throw new IllegalArgumentException("level must be 1 or greater.");
        if (activeMillis < 0 || shotsFired < 0 || shotsHit < 0 || enemiesDefeated < 0)
            throw new IllegalArgumentException("Stage values must not be negative.");
        this.level = level;
        this.activeMillis = activeMillis;
        this.shotsFired = shotsFired;
        this.shotsHit = shotsHit;
        this.enemiesDefeated = enemiesDefeated;
    }

    public int getLevel() { return this.level; }
    public long getActiveMillis() { return this.activeMillis; }
    public int getShotsFired() { return this.shotsFired; }
    public int getShotsHit() { return this.shotsHit; }
    public int getEnemiesDefeated() { return this.enemiesDefeated; }
}
