package records;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Samples a RunSession's active clock; paused time never advances this clock. */
public final class GhostRecorder {
    private final List<GhostTrack.Sample> samples = new ArrayList<>();
    private long previousMillis;
    private int previousX;
    private int previousScore;
    private boolean overflow;

    public void sample(final long activeMillis, final int x, final int score) {
        if (activeMillis < 0 || x < 0 || (!this.samples.isEmpty() && activeMillis < this.previousMillis))
            throw new IllegalArgumentException("Ghost observations must be monotonic.");
        if (this.overflow) return;
        if (this.samples.isEmpty()) {
            // Callers establish the observation at the start of active play.
            if (activeMillis != 0)
                throw new IllegalArgumentException("First observation must be at active time zero.");
            this.samples.add(new GhostTrack.Sample(0, x, score));
        } else {
            long next = this.samples.size() * GhostTrack.INTERVAL_MILLIS;
            while (next <= activeMillis) {
                if (this.samples.size() == GhostTrack.MAX_SAMPLES) {
                    this.overflow = true;
                    this.samples.clear();
                    return;
                }
                // Interpolate position across a late frame; scores are discrete facts.
                double fraction = (double) (next - this.previousMillis)
                        / (activeMillis - this.previousMillis);
                int sampledX = (int) Math.round(this.previousX + ((double) x - this.previousX) * fraction);
                int sampledScore = next == activeMillis ? score : this.previousScore;
                this.samples.add(new GhostTrack.Sample(next, sampledX, sampledScore));
                next += GhostTrack.INTERVAL_MILLIS;
            }
        }
        this.previousMillis = activeMillis;
        this.previousX = x;
        this.previousScore = score;
    }

    public Optional<GhostTrack> finish(final RunRecord run) {
        return this.overflow || this.samples.isEmpty() || run.getMode() == RunMode.UNKNOWN
                ? Optional.empty() : Optional.of(new GhostTrack(run, this.samples));
    }
}
