package records;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Immutable summary of one completed game run.
 */
public final class RunRecord {

	/** Unique identifier for the run. */
	private final String runId;
    private final RunMode mode;
	/** Final score. */
	private final int score;
	/** Total number of enemies defeated. */
	private final int enemiesDefeated;
	/** Active play duration, excluding inactive segments. */
	private final long activeDurationMillis;
	/** Time at which the run completed, in Unix epoch milliseconds. */
	private final long completionTimeMillis;
    private final List<StageRecord> stages;

	/**
	 * Creates a completed run record.
	 *
	 * @param runId
	 *            Unique, non-blank run identifier.
	 * @param score
	 *            Final score.
	 * @param enemiesDefeated
	 *            Total number of enemies defeated.
	 * @param activeDurationMillis
	 *            Active play duration in milliseconds.
	 * @param completionTimeMillis
	 *            Completion time in Unix epoch milliseconds.
	 */
	public RunRecord(final String runId, final int score,
			final int enemiesDefeated, final long activeDurationMillis,
			final long completionTimeMillis) {
        this(runId, score, enemiesDefeated, activeDurationMillis, completionTimeMillis, RunMode.UNKNOWN);
    }

    public RunRecord(final String runId, final int score,
            final int enemiesDefeated, final long activeDurationMillis,
            final long completionTimeMillis, final RunMode mode) {
		this(runId, score, enemiesDefeated, activeDurationMillis,
				completionTimeMillis, mode, Collections.<StageRecord>emptyList());
	}

	public RunRecord(final String runId, final int score,
			final int enemiesDefeated, final long activeDurationMillis,
			final long completionTimeMillis, final RunMode mode,
			final List<StageRecord> stages) {
		if (runId == null || runId.trim().length() == 0)
			throw new IllegalArgumentException("runId must not be blank.");
		if (enemiesDefeated < 0)
			throw new IllegalArgumentException(
					"enemiesDefeated must not be negative.");
		if (activeDurationMillis < 0)
			throw new IllegalArgumentException(
					"activeDurationMillis must not be negative.");
		if (completionTimeMillis <= 0)
			throw new IllegalArgumentException(
					"completionTimeMillis must be positive.");

		this.runId = runId;
        this.mode = java.util.Objects.requireNonNull(mode, "mode");
		this.score = score;
		this.enemiesDefeated = enemiesDefeated;
		this.activeDurationMillis = activeDurationMillis;
		this.completionTimeMillis = completionTimeMillis;
        if (stages == null)
            throw new IllegalArgumentException("stages must not be null.");
        Set<Integer> seenStages = new HashSet<Integer>();
        for (StageRecord stage : stages) {
            if (stage == null || !seenStages.add(stage.getStageNumber()))
                throw new IllegalArgumentException("Stage numbers must be unique.");
        }
        this.stages = Collections.unmodifiableList(new ArrayList<StageRecord>(stages));
	}

	/** @return the unique run identifier. */
	public String getRunId() {
		return this.runId;
	}

    public RunMode getMode() { return this.mode; }

	/** @return the final score. */
	public int getScore() {
		return this.score;
	}

	/** @return the total number of enemies defeated. */
	public int getEnemiesDefeated() {
		return this.enemiesDefeated;
	}

	/** @return the active play duration in milliseconds. */
	public long getActiveDurationMillis() {
		return this.activeDurationMillis;
	}

	/** @return the completion time in Unix epoch milliseconds. */
	public long getCompletionTimeMillis() {
		return this.completionTimeMillis;
	}

    /** Empty for older profiles or modes without campaign-stage data. */
    public List<StageRecord> getStages() { return this.stages; }
}
