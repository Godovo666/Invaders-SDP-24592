package records;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ThreadFactory;

/** Coordinates run records, achievements, notifications, and local saving. */
public final class RecordsService {
    /** Long Haul: active time in one Infinite Mode run (3.9). */
    static final long LONG_HAUL_MILLIS = 120000L;
    /** Sharpshooter: minimum shots and accuracy in one cleared stage (3.9). */
    static final int SHARPSHOOTER_MIN_SHOTS = 20;
    static final int SHARPSHOOTER_PERCENT = 80;

    /** KAN-31: later style achievements and hidden titles do not change this milestone. */
    private static final Set<Achievement> COMPLETIONIST_PREREQUISITES = Collections.unmodifiableSet(
            EnumSet.of(Achievement.FIRST_RUN, Achievement.FIRST_ENEMY,
                    Achievement.TWENTY_ENEMIES, Achievement.SIXTY_SECONDS,
                    Achievement.BEAT_HIGH_SCORE, Achievement.SURVIVAL_CHALLENGE));
    private final ProfileStore store;
    private final GhostStore ghostStore;
    private final Map<RunMode, GhostTrack> ghosts = new java.util.EnumMap<>(RunMode.class);
    private volatile String ghostWarning;
    private final ExecutorService writer;
    private final Map<String, RunRecord> records = new LinkedHashMap<String, RunRecord>();
    private final Map<String, Long> unlockTimes = new LinkedHashMap<String, Long>();
    private final Deque<Achievement> notifications = new ArrayDeque<Achievement>();
    private final List<Achievement> currentRunUnlocks = new ArrayList<Achievement>();
    private final Set<String> seenDefeatEvents = new HashSet<String>();
    /** Stage fact event IDs seen in the active run, kept across its stages. */
    private final Set<String> seenStageEvents = new HashSet<String>();
    /** Stage facts (KAN-25 events) for the current Campaign stage. */
    private int stageShots;
    private int stageMisses;
    private int stagePlayerHits;
    private String activeRunId;
    private int activeRunDefeats;
    private boolean activeRunInfinite;
    private boolean writesBlocked;
    private boolean closed;
    private final String loadWarning;
    private volatile String saveError;
    private long saveRevision;

    public RecordsService(final Path file) {
        this(file, new GhostStore(file.toAbsolutePath().getParent()));
    }

    RecordsService(final Path file, final GhostStore ghostStore) {
        this.store = new ProfileStore(file);
        this.ghostStore = ghostStore;
        for (RunMode mode : new RunMode[] { RunMode.CAMPAIGN, RunMode.INFINITE }) {
            loadGhost(file, mode);
        }
		this.writer = Executors.newSingleThreadExecutor(new ThreadFactory() {
			public Thread newThread(final Runnable runnable) {
				Thread thread = new Thread(runnable, "records-profile-writer");
				thread.setDaemon(true);
				return thread;
			}
		});
        try {
            ProfileSnapshot snapshot = this.store.load();
            for (RunRecord record : snapshot.getRecords())
                this.records.put(record.getRunId(), record);
            this.unlockTimes.putAll(snapshot.getUnlockTimes());
        } catch (IOException exception) {
            this.writesBlocked = true;
            this.saveError = "Profile load failed; existing files are protected: "
                    + exception.getMessage();
        }
        this.loadWarning = this.store.getLoadWarning();
        // Existing profiles may already contain every prerequisite from an older build.
        if (!this.writesBlocked && !this.unlockTimes.isEmpty()) {
            long latestPrerequisiteTime = 0;
            for (Achievement prerequisite : COMPLETIONIST_PREREQUISITES) {
                Long unlockedAt = this.unlockTimes.get(prerequisite.getId());
                if (unlockedAt != null)
                    latestPrerequisiteTime = Math.max(latestPrerequisiteTime, unlockedAt.longValue());
            }
            unlockCompletionist(latestPrerequisiteTime, false);
        }
    }

    private void loadGhost(final Path profile, final RunMode mode) {
        try {
            GhostTrack track = readGhost(profile, mode);
            if (track == null || track.getSampleCount() == 0)
                throw new IOException("Ghost has no usable samples.");
            this.ghosts.put(mode, track);
        } catch (NoSuchFileException missing) {
            // Neither storage format has a recording yet.
        } catch (IOException exception) {
            this.ghostWarning = "Ghost disabled for " + mode + ": " + exception.getMessage();
            java.util.logging.Logger.getLogger(RecordsService.class.getName()).warning(this.ghostWarning);
        }
    }

    private GhostTrack readGhost(final Path profile, final RunMode mode) throws IOException {
        GhostTrack.Mode ghostMode = mode.ghostMode();
        try {
            if (Files.size(this.ghostStore.fileFor(ghostMode)) > GhostStore.MAX_FILE_BYTES)
                throw new IOException("Ghost file exceeds the size limit.");
        } catch (NoSuchFileException missing) {
            return LegacyGhostReader.read(profile, mode);
        }
        return this.ghostStore.load(ghostMode).orElse(null);
    }

    public synchronized void startRun(final String runId) {
        startRun(runId, false);
    }

    /** Infinite Mode runs count toward Long Haul and never clear a Campaign stage. */
    public synchronized void startRun(final String runId, final boolean infiniteMode) {
        if (this.closed) throw new IllegalStateException("Records service is closed.");
        if (runId == null || runId.trim().isEmpty()) throw new IllegalArgumentException("runId must not be blank.");
        this.activeRunId = runId;
        this.activeRunDefeats = 0;
        this.activeRunInfinite = infiniteMode;
        this.seenDefeatEvents.clear();
        this.currentRunUnlocks.clear();
        this.seenStageEvents.clear();
        resetStage();
    }

    public synchronized void abandonRun(final String runId) {
        if (runId != null && runId.equals(this.activeRunId)) {
            this.activeRunId = null;
            this.seenDefeatEvents.clear();
            this.seenStageEvents.clear();
            resetStage();
        }
    }

    /** Accepts each source event once; safe for a future shared enemy event hook. */
    public synchronized boolean enemyDefeated(final String runId,
            final String eventId) {
        return enemyDefeated(runId, eventId, false);
    }

    /** As above; {@code specialShip} marks the special (UFO) ship for UFO Hunter. */
    public synchronized boolean enemyDefeated(final String runId,
            final String eventId, final boolean specialShip) {
        if (this.closed || runId == null || !runId.equals(this.activeRunId)
                || eventId == null || eventId.trim().length() == 0
                || !this.seenDefeatEvents.add(eventId))
            return false;
        this.activeRunDefeats++;
        unlock(Achievement.FIRST_ENEMY, System.currentTimeMillis());
        if (this.activeRunDefeats >= 20)
            unlock(Achievement.TWENTY_ENEMIES, System.currentTimeMillis());
        if (specialShip)
            unlock(Achievement.UFO_HUNTER, System.currentTimeMillis());
        return true;
    }

    public synchronized void activeDuration(final String runId,
            final long durationMillis) {
        if (!this.closed && runId != null && runId.equals(this.activeRunId)
                && durationMillis >= 60000L)
            unlock(Achievement.SIXTY_SECONDS, System.currentTimeMillis());
        if (!this.closed && runId != null && runId.equals(this.activeRunId)
                && this.activeRunInfinite && durationMillis >= LONG_HAUL_MILLIS)
            unlock(Achievement.LONG_HAUL, System.currentTimeMillis());
    }

    /** A player shot in the current Campaign stage. Each event ID counts once. */
    public synchronized boolean shotFired(final String runId, final String eventId) {
        if (!acceptStageEvent("shot", runId, eventId))
            return false;
        this.stageShots++;
        return true;
    }

    /** A player shot that left the screen without hitting anything. */
    public synchronized boolean bulletMissed(final String runId, final String eventId) {
        if (!acceptStageEvent("miss", runId, eventId))
            return false;
        this.stageMisses++;
        return true;
    }

    /** A hit on the player that cost a life. */
    public synchronized boolean playerHit(final String runId, final String eventId) {
        if (!acceptStageEvent("hit", runId, eventId))
            return false;
        this.stagePlayerHits++;
        return true;
    }

    /**
     * Judges the stage achievements for the cleared Campaign stage, then starts
     * counting the next stage. Shots that did not miss count as hits.
     */
    public synchronized boolean stageCleared(final String runId, final String eventId) {
        if (!acceptStageEvent("clear", runId, eventId))
            return false;
        long now = System.currentTimeMillis();
        unlock(Achievement.STAGE_PIONEER, now);
        if (this.stagePlayerHits == 0)
            unlock(Achievement.UNTOUCHABLE, now);
        int hits = Math.max(0, this.stageShots - this.stageMisses);
        if (this.stageShots >= SHARPSHOOTER_MIN_SHOTS
                && hits * 100L >= this.stageShots * (long) SHARPSHOOTER_PERCENT)
            unlock(Achievement.SHARPSHOOTER, now);
        resetStage();
        return true;
    }

    /**
     * Stage facts count only for the active Campaign run, once per event ID and
     * kind. KAN-25 reuses a bullet's flight ID for its shot and its miss, so the
     * kind is part of the key.
     */
    private boolean acceptStageEvent(final String kind, final String runId,
            final String eventId) {
        return !this.closed && runId != null && runId.equals(this.activeRunId)
                && !this.activeRunInfinite && eventId != null
                && eventId.trim().length() > 0 && this.seenStageEvents.add(kind + ":" + eventId);
    }

    private void resetStage() {
        this.stageShots = 0;
        this.stageMisses = 0;
        this.stagePlayerHits = 0;
    }

    public boolean completeRun(final RunRecord record) {
        return completeRunWithComparison(record).isPresent();
    }

    /**
     * Records a completed run and compares it with the prior personal best
     * under the same lock. Returns empty if the completion was not accepted.
     */
    public synchronized Optional<PersonalBestComparison> completeRunWithComparison(
            final RunRecord record) {
        return completeRunWithComparison(record, Optional.empty());
    }

    /** Accepts sampling from the same completed session, never from an abandoned run. */
    public synchronized Optional<PersonalBestComparison> completeRunWithComparison(
            final RunRecord record, final Optional<GhostTrack> ghost) {
        if (this.closed || record == null || this.records.containsKey(record.getRunId()))
            return Optional.empty();
        GhostTrack candidate = ghost.orElse(null);
        if (candidate != null && (record.getMode() == RunMode.UNKNOWN
                || candidate.getMode() != record.getMode().ghostMode()
                || !candidate.getRunId().equals(record.getRunId())
                || candidate.getFinalScore() != record.getScore()
                || candidate.getSampleCount() == 0
                || (candidate.hasExactDuration()
                        && candidate.getDurationMillis() != record.getActiveDurationMillis())
                || candidate.getDurationMillis() > record.getActiveDurationMillis()))
            throw new IllegalArgumentException("Ghost must match the completed record.");
        if (candidate != null && !record.getRunId().equals(this.activeRunId))
            return Optional.empty();
        OptionalInt modeBest = getHighestScore(record.getMode());
        boolean firstRun = this.records.isEmpty();
        int previousBest = getHighestScore();
        // Every save containing a completion achievement also contains its run.
        this.records.put(record.getRunId(), record);
        if (record.getEnemiesDefeated() >= 1) unlock(Achievement.FIRST_ENEMY, record.getCompletionTimeMillis());
        if (record.getEnemiesDefeated() >= 20) unlock(Achievement.TWENTY_ENEMIES, record.getCompletionTimeMillis());
        if (record.getActiveDurationMillis() >= 60000L) unlock(Achievement.SIXTY_SECONDS, record.getCompletionTimeMillis());
        if (firstRun)
            unlock(Achievement.FIRST_RUN, record.getCompletionTimeMillis());
        if (!firstRun && record.getScore() > previousBest)
            unlock(Achievement.BEAT_HIGH_SCORE, record.getCompletionTimeMillis());
        // The last frame may cross the threshold after the final duration report.
        if (this.activeRunInfinite && record.getRunId().equals(this.activeRunId)
                && record.getActiveDurationMillis() >= LONG_HAUL_MILLIS)
            unlock(Achievement.LONG_HAUL, record.getCompletionTimeMillis());
        if (record.getRunId().equals(this.activeRunId))
            this.activeRunId = null;
        enqueueSave();
        if (candidate != null && (!modeBest.isPresent() || record.getScore() > modeBest.getAsInt())) {
            this.ghosts.put(record.getMode(), candidate);
            if (!this.writesBlocked) this.writer.execute(() -> {
                try { this.ghostStore.save(candidate); }
                catch (IOException exception) {
                    this.ghostWarning = "Ghost save failed; records are unaffected: " + exception.getMessage();
                    java.util.logging.Logger.getLogger(RecordsService.class.getName()).warning(this.ghostWarning);
                }
            });
        }
        return Optional.of(new PersonalBestComparison(record.getScore(),
                firstRun ? OptionalInt.empty() : OptionalInt.of(previousBest)));
    }

    /** Saves a challenge victory without adding a regular run or gameplay notification. */
    public synchronized boolean completeSurvivalChallenge() {
        return completeSurvivalChallengeWithUnlocks().contains(Achievement.SURVIVAL_CHALLENGE);
    }

    /** Returns only this victory's unlocks, leaving regular-run feedback untouched. */
    public synchronized List<Achievement> completeSurvivalChallengeWithUnlocks() {
        return completeSurvivalChallengeWithUnlocks(-1);
    }

    /**
     * Like {@link #completeSurvivalChallengeWithUnlocks()}, and a clear with zero shots fired
     * also unlocks the hidden Cosmic Pacifist title. A negative count means "unknown".
     */
    public synchronized List<Achievement> completeSurvivalChallengeWithUnlocks(final int shotsFired) {
        if (this.closed) return Collections.emptyList();
        boolean hadCompletionist = this.unlockTimes.containsKey(Achievement.ALL_ACHIEVEMENTS.getId());
        List<Achievement> unlocked = new ArrayList<Achievement>();
        if (unlock(Achievement.SURVIVAL_CHALLENGE, System.currentTimeMillis(), false))
            unlocked.add(Achievement.SURVIVAL_CHALLENGE);
        if (!hadCompletionist && this.unlockTimes.containsKey(Achievement.ALL_ACHIEVEMENTS.getId()))
            unlocked.add(Achievement.ALL_ACHIEVEMENTS);
        if (shotsFired == 0 && unlock(Achievement.SURVIVAL_PACIFIST, System.currentTimeMillis(), false))
            unlocked.add(Achievement.SURVIVAL_PACIFIST);
        return Collections.unmodifiableList(unlocked);
    }

    private void unlock(final Achievement achievement, final long timeMillis) {
        unlock(achievement, timeMillis, true);
    }

    private boolean unlock(final Achievement achievement, final long timeMillis,
            final boolean duringRun) {
        if (this.unlockTimes.containsKey(achievement.getId()))
            return false;
        this.unlockTimes.put(achievement.getId(), Long.valueOf(timeMillis));
        if (duringRun) {
            this.currentRunUnlocks.add(achievement);
            this.notifications.addLast(achievement);
        }
        if (achievement != Achievement.ALL_ACHIEVEMENTS)
            unlockCompletionist(timeMillis, duringRun);
        enqueueSave();
        return true;
    }

    private void unlockCompletionist(final long timeMillis, final boolean duringRun) {
        if (this.unlockTimes.containsKey(Achievement.ALL_ACHIEVEMENTS.getId())) return;
        for (Achievement achievement : COMPLETIONIST_PREREQUISITES) {
            if (!this.unlockTimes.containsKey(achievement.getId()))
                return;
        }
        unlock(Achievement.ALL_ACHIEVEMENTS, timeMillis, duringRun);
    }


    private ProfileSnapshot snapshot() {
        return new ProfileSnapshot(new ArrayList<RunRecord>(this.records.values()),
                this.unlockTimes);
    }

    public synchronized Achievement pollNotification() {
        return this.notifications.pollFirst();
    }

    public synchronized List<Achievement> getCurrentRunUnlocks() {
        return Collections.unmodifiableList(
                new ArrayList<Achievement>(this.currentRunUnlocks));
    }

    public synchronized List<RunRecord> getTopRuns() {
        List<RunRecord> result = new ArrayList<RunRecord>(this.records.values());
        Collections.sort(result, new Comparator<RunRecord>() {
            public int compare(final RunRecord first, final RunRecord second) {
                int scoreOrder = Integer.compare(second.getScore(), first.getScore());
                if (scoreOrder != 0)
                    return scoreOrder;
                int timeOrder = Long.compare(first.getCompletionTimeMillis(),
                        second.getCompletionTimeMillis());
                return timeOrder != 0 ? timeOrder
                        : first.getRunId().compareTo(second.getRunId());
            }
        });
        if (result.size() > 10)
            result = new ArrayList<RunRecord>(result.subList(0, 10));
        return Collections.unmodifiableList(result);
    }

    /** All retained completed runs, ordered by completion time (newest first). */
    public synchronized List<RunRecord> getAllRuns() {
        List<RunRecord> result = new ArrayList<RunRecord>(this.records.values());
        Collections.sort(result, (a, b) -> Long.compare(
                b.getCompletionTimeMillis(), a.getCompletionTimeMillis()));
        return Collections.unmodifiableList(result);
    }

    public synchronized int getHighestScore() {
        int result = 0;
        if (!this.records.isEmpty())
            result = Integer.MIN_VALUE;
        for (RunRecord record : this.records.values())
            result = Math.max(result, record.getScore());
        return result;
    }

    /** Mode bests use explicit metadata; old mixed-mode records remain UNKNOWN. */
    public synchronized OptionalInt getHighestScore(final RunMode mode) {
        GhostTrack saved = this.ghosts.get(mode);
        OptionalInt best = saved == null ? OptionalInt.empty()
                : OptionalInt.of(saved.getFinalScore());
        for (RunRecord run : this.records.values()) {
            if (run.getMode() == mode && (!best.isPresent() || run.getScore() > best.getAsInt()))
                best = OptionalInt.of(run.getScore());
        }
        return best;
    }

    /** Never expose an older ghost after a higher mode best loses its recording. */
    public synchronized Optional<GhostTrack> getGhost(final RunMode mode) {
        GhostTrack ghost = this.ghosts.get(mode);
        if (ghost == null || ghost.getFinalScore() != getHighestScore(mode).orElseThrow())
            return Optional.empty();
        return Optional.of(ghost);
    }

    public String getGhostWarning() { return this.ghostWarning; }

    public synchronized int getMostEnemiesDefeated() {
        int result = 0;
        for (RunRecord record : this.records.values())
            result = Math.max(result, record.getEnemiesDefeated());
        return result;
    }

    public synchronized long getLongestSurvivalMillis() {
        long result = 0;
        for (RunRecord record : this.records.values())
            result = Math.max(result, record.getActiveDurationMillis());
        return result;
    }

    public synchronized Long getUnlockTime(final Achievement achievement) {
        return this.unlockTimes.get(achievement.getId());
    }

    /** Counts Completionist prerequisites, excluding the meta-achievement itself. */
    public synchronized int getCompletionistProgress() {
        int earned = 0;
        for (Achievement achievement : COMPLETIONIST_PREREQUISITES) {
            if (this.unlockTimes.containsKey(achievement.getId()))
                earned++;
        }
        return earned;
    }

    public static int getCompletionistTarget() {
        return COMPLETIONIST_PREREQUISITES.size();
    }

    public synchronized int getRecordCount() { return this.records.size(); }
    public synchronized boolean isWritesBlocked() { return this.writesBlocked; }
    public String getSaveError() { return this.saveError; }
    public String getLoadWarning() { return this.loadWarning; }

    public void close() {
        synchronized (this) {
            this.closed = true;
            this.writer.shutdown();
        }
        try {
            if (!this.writer.awaitTermination(10, TimeUnit.SECONDS)) {
                this.writer.shutdownNow();
                this.saveError = "Profile save did not finish before shutdown.";
            }
        } catch (InterruptedException exception) {
            this.writer.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    private void enqueueSave() {
        if (this.writesBlocked || this.closed) return;
        final ProfileSnapshot state=snapshot();
        final long revision=++this.saveRevision;
        this.saveError="Saving profile...";
        this.writer.execute(new Runnable() {
            public void run() {
                String error=null;
                try { store.write(state); }
                catch (IOException exception) { error="Save failed; previous data was preserved: "+exception.getMessage(); }
                synchronized (RecordsService.this) { if (revision==saveRevision) saveError=error; }
            }
        });
    }
}
