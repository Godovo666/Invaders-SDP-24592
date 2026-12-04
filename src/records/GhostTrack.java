package records;

import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable replay of one completed run for requirement 3.8: the player
 * ship's horizontal position and the score, sampled every
 * {@link #SAMPLE_INTERVAL_MILLIS} of active play.
 */
public final class GhostTrack {

    /** Game modes that each keep their own ghost. */
    public enum Mode {
        CAMPAIGN("campaign"), INFINITE("infinite");

        private final String id;

        Mode(final String id) { this.id = id; }

        public String getId() { return this.id; }

        public static Mode fromId(final String id) {
            for (Mode mode : values())
                if (mode.id.equals(id))
                    return mode;
            return null;
        }
    }

    /** Active time between two samples. */
    public static final long SAMPLE_INTERVAL_MILLIS = 100L;
    /** Upper bound that keeps a damaged count from allocating huge arrays (about 2.7 h). */
    public static final int MAX_SAMPLES = 100000;

    private final Mode mode;
    private final String runId;
    private final int finalScore;
    private final Long durationMillis;
    private final int[] positions;
    private final int[] scores;

    /**
     * @param positions ship x coordinate at sample i (time i * 100 ms); at least one sample,
     *                  none negative. The upper bound depends on the window width, which
     *                  storage does not know, so renderers clamp x to their own screen.
     * @param finalScore score when the run ended. It may differ from the last sample,
     *                  because points scored after the last 100 ms sample are only in it;
     *                  {@link #scoreAt} uses it once the run has finished.
     * @param scores    score at sample i; same length as {@code positions}
     * @throws IllegalArgumentException for an empty track, so playback never
     *         sees an index of -1
     * @deprecated This compatibility constructor has no actual run-end time.
     *             New recordings should use the constructor with durationMillis.
     */
    @Deprecated
    public GhostTrack(final Mode mode, final String runId, final int finalScore,
            final int[] positions, final int[] scores) {
        this(mode, runId, finalScore, (Long) null, positions, scores);
    }

    /**
     * Records an actual run-end time, including the partial interval after the
     * last regular sample. At that time playback switches to the final score.
     */
    public GhostTrack(final Mode mode, final String runId, final int finalScore,
            final long durationMillis, final int[] positions, final int[] scores) {
        this(mode, runId, finalScore, Long.valueOf(durationMillis), positions, scores);
    }

    private GhostTrack(final Mode mode, final String runId, final int finalScore,
            final Long durationMillis, final int[] positions, final int[] scores) {
        if (mode == null)
            throw new IllegalArgumentException("mode must not be null.");
        if (runId == null || runId.trim().isEmpty())
            throw new IllegalArgumentException("runId must not be blank.");
        if (positions == null || scores == null || positions.length != scores.length)
            throw new IllegalArgumentException("positions and scores must have equal length.");
        if (positions.length == 0)
            throw new IllegalArgumentException("a ghost needs at least one sample.");
        if (positions.length > MAX_SAMPLES)
            throw new IllegalArgumentException("too many samples.");
        if (durationMillis != null
                && durationMillis.longValue() < (positions.length - 1) * SAMPLE_INTERVAL_MILLIS)
            throw new IllegalArgumentException("duration must include every sample.");
        for (int position : positions)
            if (position < 0)
                throw new IllegalArgumentException("positions must not be negative.");
        this.mode = mode;
        this.runId = runId;
        this.finalScore = finalScore;
        this.durationMillis = durationMillis;
        this.positions = positions.clone();
        this.scores = scores.clone();
    }

    public Mode getMode() { return this.mode; }
    public String getRunId() { return this.runId; }
    public int getFinalScore() { return this.finalScore; }
    public int getSampleCount() { return this.positions.length; }
    public int getPosition(final int index) { return this.positions[index]; }
    public int getScore(final int index) { return this.scores[index]; }

    /** Whether the recording includes its actual run-end time. */
    public boolean hasExactDuration() { return this.durationMillis != null; }

    /** Actual active duration, or the last sample time for a legacy recording. */
    public long getDurationMillis() {
        return hasExactDuration() ? this.durationMillis.longValue()
                : (this.positions.length - 1) * SAMPLE_INTERVAL_MILLIS;
    }

    /** Index of the sample at or just before the given active time; always a valid index. */
    public int sampleIndexAt(final long activeMillis) {
        long index = Math.max(0L, activeMillis) / SAMPLE_INTERVAL_MILLIS;
        return (int) Math.min(index, this.positions.length - 1L);
    }

    /** True once the replayed run has ended at this active time (show the end marker). */
    public boolean isFinishedAt(final long activeMillis) {
        return hasExactDuration() ? activeMillis >= getDurationMillis()
                : activeMillis > getDurationMillis();
    }

    /** Score the ghost had at this active time; its final score after it finished. */
    public int scoreAt(final long activeMillis) {
        if (isFinishedAt(activeMillis))
            return this.finalScore;
        return this.scores[sampleIndexAt(activeMillis)];
    }

    @Override
    public boolean equals(final Object other) {
        if (!(other instanceof GhostTrack))
            return false;
        GhostTrack that = (GhostTrack) other;
        return this.mode == that.mode && this.runId.equals(that.runId)
                && this.finalScore == that.finalScore
                && Objects.equals(this.durationMillis, that.durationMillis)
                && Arrays.equals(this.positions, that.positions)
                && Arrays.equals(this.scores, that.scores);
    }

    @Override
    public int hashCode() {
        return 31 * (31 * (31 * this.runId.hashCode() + this.mode.hashCode())
                + Arrays.hashCode(this.positions)) + Objects.hashCode(this.durationMillis);
    }
}
