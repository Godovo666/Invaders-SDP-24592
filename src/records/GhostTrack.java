package records;

import java.util.List;
import java.util.Objects;

/** Immutable recording for a completed run; contains no interactive entities. */
public final class GhostTrack {
    public static final long INTERVAL_MILLIS = 100;
    // Bound both memory and disk input; a longer run still saves its normal record.
    public static final int MAX_SAMPLES = 360000;

    public record Sample(long activeMillis, int x, int score) {
        public Sample {
            if (activeMillis < 0 || activeMillis % INTERVAL_MILLIS != 0 || x < 0)
                throw new IllegalArgumentException("Invalid ghost sample.");
        }
    }

    private final RunRecord run;
    private final List<Sample> samples;

    public GhostTrack(final RunRecord run, final List<Sample> samples) {
        this.run = Objects.requireNonNull(run, "run");
        this.samples = List.copyOf(samples);
        if (run.getMode() == RunMode.UNKNOWN || samples.isEmpty()
                || samples.size() > MAX_SAMPLES)
            throw new IllegalArgumentException("Ghost requires a mode and bounded samples.");
        for (int i = 0; i < this.samples.size(); i++) {
            long time = this.samples.get(i).activeMillis();
            if (time != i * INTERVAL_MILLIS || time > run.getActiveDurationMillis())
                throw new IllegalArgumentException("Ghost samples must follow the active timeline.");
        }
    }

    public RunRecord getRun() { return this.run; }
    public List<Sample> getSamples() { return this.samples; }
}
