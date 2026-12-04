package records;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Samples a RunSession's active clock; paused time never advances this clock. */
public final class GhostRecorder {
    private record Sample(int x, int score) {}

    private final List<Sample> samples = new ArrayList<>();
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
            this.samples.add(new Sample(x, score));
        } else {
            long next = this.samples.size() * GhostTrack.SAMPLE_INTERVAL_MILLIS;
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
                this.samples.add(new Sample(sampledX, sampledScore));
                next += GhostTrack.SAMPLE_INTERVAL_MILLIS;
            }
        }
        this.previousMillis = activeMillis;
        this.previousX = x;
        this.previousScore = score;
    }

    public Optional<GhostTrack> finish(final RunRecord run) {
        if (this.overflow || this.samples.isEmpty() || run.getMode() == RunMode.UNKNOWN)
            return Optional.empty();
        int[] positions = new int[this.samples.size()];
        int[] scores = new int[this.samples.size()];
        for (int i = 0; i < this.samples.size(); i++) {
            Sample sample = this.samples.get(i);
            positions[i] = sample.x();
            scores[i] = sample.score();
        }
        return Optional.of(new GhostTrack(run.getMode().ghostMode(), run.getRunId(),
                run.getScore(), run.getActiveDurationMillis(), positions, scores));
    }
}
