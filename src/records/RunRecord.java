package records;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable summary of one completed game run.
 */
public final class RunRecord {

	/** Unique identifier for the run. */
	private final String runId;
	/** Final score. */
	private final int score;
	/** Total number of enemies defeated. */
	private final int enemiesDefeated;
	/** Active play duration, excluding inactive segments. */
	private final long activeDurationMillis;
	/** Time at which the run completed, in Unix epoch milliseconds. */
	private final long completionTimeMillis;
	/** Cleared stages in play order; empty until per-stage capture (3.10) exists. */
	private final List<StageResult> stages;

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
		this(runId, score, enemiesDefeated, activeDurationMillis,
				completionTimeMillis, Collections.<StageResult>emptyList());
	}

	public RunRecord(final String runId, final int score,
			final int enemiesDefeated, final long activeDurationMillis,
			final long completionTimeMillis, final List<StageResult> stages) {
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
		this.score = score;
		this.enemiesDefeated = enemiesDefeated;
		this.activeDurationMillis = activeDurationMillis;
		this.completionTimeMillis = completionTimeMillis;
		if (stages == null)
			throw new IllegalArgumentException("stages must not be null.");
		List<StageResult> copy = new ArrayList<StageResult>(stages);
		for (StageResult stage : copy)
			if (stage == null)
				throw new IllegalArgumentException("stages must not contain null.");
		this.stages = Collections.unmodifiableList(copy);
	}

	/** @return the unique run identifier. */
	public String getRunId() {
		return this.runId;
	}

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

	public List<StageResult> getStages() {
		return this.stages;
	}
}
