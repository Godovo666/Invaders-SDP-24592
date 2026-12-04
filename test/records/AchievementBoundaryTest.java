package records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * KAN-13: boundaries of the five 3.5 achievements that RecordsSmokeTest does
 * not already cover, and one-time unlocks across a restart.
 */
class AchievementBoundaryTest {
    @TempDir
    Path directory;

    private RecordsService service() {
        return new RecordsService(this.directory.resolve("profile.properties"));
    }

    private static void complete(final RecordsService service, final String runId,
            final int score, final int defeats, final long durationMillis, final long completedAt) {
        service.startRun(runId);
        assertTrue(service.completeRun(new RunRecord(runId, score, defeats,
                durationMillis, completedAt)), "run " + runId + " is recorded");
    }

    @Test
    void valuesAboveTheThresholdsUnlockOnCompletion() {
        RecordsService service = service();
        complete(service, "above", 100, 21, 60001L, 1000L);
        assertNotNull(service.getUnlockTime(Achievement.TWENTY_ENEMIES));
        assertNotNull(service.getUnlockTime(Achievement.SIXTY_SECONDS));
        assertNotNull(service.getUnlockTime(Achievement.FIRST_ENEMY));
        service.close();
    }

    @Test
    void defeatsAndSurvivalTimeAreNotAddedAcrossRuns() {
        RecordsService service = service();
        service.startRun("a");
        for (int i = 0; i < 10; i++)
            service.enemyDefeated("a", "a-" + i);
        service.activeDuration("a", 40000L);
        service.completeRun(new RunRecord("a", 100, 10, 40000L, 1000L));
        service.startRun("b");
        for (int i = 0; i < 10; i++)
            service.enemyDefeated("b", "b-" + i);
        service.activeDuration("b", 40000L);
        service.completeRun(new RunRecord("b", 50, 10, 40000L, 2000L));

        assertNull(service.getUnlockTime(Achievement.TWENTY_ENEMIES),
                "10 + 10 defeats in two runs is not 20 in one run");
        assertNull(service.getUnlockTime(Achievement.SIXTY_SECONDS),
                "40 s + 40 s in two runs is not 60 s in one run");
        service.close();
    }

    @Test
    void firstRunNeverBeatsAHighScore() {
        RecordsService service = service();
        complete(service, "first", 9999, 0, 1000L, 1000L);
        assertNotNull(service.getUnlockTime(Achievement.FIRST_RUN));
        assertNull(service.getUnlockTime(Achievement.BEAT_HIGH_SCORE),
                "there is no previous high score on the first run");
        service.close();
    }

    @Test
    void beatingTheLastRunIsNotEnoughWithoutBeatingTheBest() {
        RecordsService service = service();
        complete(service, "best", 500, 0, 1000L, 1000L);
        complete(service, "low", 300, 0, 1000L, 2000L);
        complete(service, "middle", 400, 0, 1000L, 3000L);
        assertNull(service.getUnlockTime(Achievement.BEAT_HIGH_SCORE),
                "400 beats the last run (300) but not the high score (500)");
        complete(service, "new-best", 501, 0, 1000L, 4000L);
        assertEquals(Long.valueOf(4000L), service.getUnlockTime(Achievement.BEAT_HIGH_SCORE));
        service.close();
    }

    @Test
    void abandonedRunDoesNotCountAsACompletedRun() {
        RecordsService service = service();
        service.startRun("quit");
        assertTrue(service.enemyDefeated("quit", "quit-1"));
        service.abandonRun("quit");
        assertFalse(service.enemyDefeated("quit", "quit-2"),
                "defeats after abandoning are rejected");
        service.activeDuration("quit", 60000L);

        assertNotNull(service.getUnlockTime(Achievement.FIRST_ENEMY),
                "a defeat before quitting still happened");
        assertNull(service.getUnlockTime(Achievement.FIRST_RUN));
        assertNull(service.getUnlockTime(Achievement.SIXTY_SECONDS),
                "time reported after abandoning is ignored");
        assertEquals(0, service.getRecordCount());
        service.close();
    }

    @Test
    void unlocksHappenOnceAndSurviveARestart() {
        RecordsService first = service();
        complete(first, "one", 100, 20, 60000L, 1000L);
        complete(first, "two", 200, 0, 1000L, 2000L);
        // Only the five 3.5 achievements: later ones have their own conditions.
        List<Achievement> all = Arrays.asList(Achievement.FIRST_RUN, Achievement.FIRST_ENEMY,
                Achievement.TWENTY_ENEMIES, Achievement.SIXTY_SECONDS, Achievement.BEAT_HIGH_SCORE);
        long[] times = new long[all.size()];
        for (int i = 0; i < times.length; i++) {
            assertNotNull(first.getUnlockTime(all.get(i)), all.get(i) + " unlocked");
            times[i] = first.getUnlockTime(all.get(i)).longValue();
        }
        while (first.pollNotification() != null) {
            // Drain notifications already shown in the first session.
        }
        first.close();

        RecordsService restarted = service();
        assertNull(restarted.pollNotification(), "a restart does not replay notifications");
        restarted.startRun("three");
        for (int i = 0; i < 25; i++)
            restarted.enemyDefeated("three", "three-" + i);
        restarted.activeDuration("three", 90000L);
        restarted.completeRun(new RunRecord("three", 300, 25, 90000L, 3000L));

        for (Achievement achievement : all)
            assertFalse(restarted.getCurrentRunUnlocks().contains(achievement),
                    achievement + " is not unlocked again");
        for (Achievement notice = restarted.pollNotification(); notice != null;
                notice = restarted.pollNotification())
            assertFalse(all.contains(notice), notice + " is not notified again");
        for (int i = 0; i < times.length; i++)
            assertEquals(Long.valueOf(times[i]), restarted.getUnlockTime(all.get(i)),
                    all.get(i) + " keeps its first unlock time");
        restarted.close();
    }
}
