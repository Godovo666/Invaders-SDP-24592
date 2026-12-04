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

/** KAN-29: thresholds and one-time unlocks of the five 3.9 style achievements. */
class StyleAchievementTest {
    @TempDir
    Path directory;

    private int nextEvent;

    private RecordsService service() {
        return new RecordsService(this.directory.resolve("profile.properties"));
    }

    /** Sends one stage's facts as separate events, then clears the stage. */
    private boolean playStage(final RecordsService service, final String runId,
            final int shots, final int misses, final int playerHits) {
        for (int i = 0; i < shots; i++)
            service.shotFired(runId, "shot-" + this.nextEvent++);
        for (int i = 0; i < misses; i++)
            service.bulletMissed(runId, "miss-" + this.nextEvent++);
        for (int i = 0; i < playerHits; i++)
            service.playerHit(runId, "hit-" + this.nextEvent++);
        return service.stageCleared(runId, "clear-" + this.nextEvent++);
    }

    @Test
    void sharpshooterNeedsTwentyShotsAndEightyPercent() {
        RecordsService service = service();
        service.startRun("run");
        playStage(service, "run", 19, 0, 1);
        assertNull(service.getUnlockTime(Achievement.SHARPSHOOTER), "19 shots are too few");
        playStage(service, "run", 20, 5, 1);
        assertNull(service.getUnlockTime(Achievement.SHARPSHOOTER), "15/20 = 75% is below 80%");
        playStage(service, "run", 20, 4, 1);
        assertNotNull(service.getUnlockTime(Achievement.SHARPSHOOTER), "16/20 is exactly 80%");
        service.close();
    }

    @Test
    void sharpshooterAboveTheThreshold() {
        RecordsService service = service();
        service.startRun("run");
        playStage(service, "run", 41, 8, 1);
        assertNotNull(service.getUnlockTime(Achievement.SHARPSHOOTER), "33/41 is above 80%");
        service.close();
    }

    @Test
    void stageCountsDoNotCarryOverToTheNextStage() {
        RecordsService service = service();
        service.startRun("run");
        playStage(service, "run", 10, 0, 1);
        playStage(service, "run", 10, 0, 0);
        assertNull(service.getUnlockTime(Achievement.SHARPSHOOTER),
                "10 + 10 shots in two stages is not 20 in one stage");
        assertNotNull(service.getUnlockTime(Achievement.UNTOUCHABLE),
                "the hit in stage 1 does not spoil stage 2");
        service.close();
    }

    @Test
    void repeatedEventIdsCountOnce() {
        RecordsService service = service();
        service.startRun("run");
        for (int i = 0; i < 20; i++)
            assertTrue(service.shotFired("run", "shot-" + i));
        assertFalse(service.shotFired("run", "shot-0"), "a redelivered shot is ignored");
        for (int i = 0; i < 5; i++)
            service.bulletMissed("run", "miss");
        assertTrue(service.stageCleared("run", "clear"));
        assertNotNull(service.getUnlockTime(Achievement.SHARPSHOOTER),
                "one miss redelivered five times is still one miss: 19/20");
        assertFalse(service.stageCleared("run", "clear"), "a redelivered clear is ignored");
        service.close();
    }

    @Test
    void aMissSharingItsShotsFlightIdStillCounts() {
        // KAN-25 publishes a shot and its later miss with the same bullet flight ID.
        RecordsService service = service();
        service.startRun("run");
        for (int i = 0; i < 20; i++) {
            assertTrue(service.shotFired("run", "flight-" + i));
            assertTrue(service.bulletMissed("run", "flight-" + i), "a miss is not a duplicate shot");
        }
        assertFalse(service.bulletMissed("run", "flight-0"), "the same miss counts once");
        service.stageCleared("run", "clear");
        assertNull(service.getUnlockTime(Achievement.SHARPSHOOTER), "0/20 hits");
        service.close();
    }

    @Test
    void untouchableNeedsNoLifeLostInTheStage() {
        RecordsService service = service();
        service.startRun("run");
        playStage(service, "run", 0, 0, 1);
        assertNull(service.getUnlockTime(Achievement.UNTOUCHABLE));
        playStage(service, "run", 0, 0, 0);
        assertNotNull(service.getUnlockTime(Achievement.UNTOUCHABLE));
        service.close();
    }

    @Test
    void stagePioneerUnlocksOnTheFirstClearAndIsHidden() {
        RecordsService service = service();
        service.startRun("run");
        assertTrue(playStage(service, "run", 0, 0, 2));
        assertNotNull(service.getUnlockTime(Achievement.STAGE_PIONEER));
        assertTrue(Achievement.STAGE_PIONEER.isHidden());
        for (Achievement achievement : Achievement.values())
            if (achievement != Achievement.STAGE_PIONEER
                    && achievement != Achievement.SURVIVAL_PACIFIST)
                assertFalse(achievement.isHidden(), achievement + " is not hidden");
        service.close();
    }

    @Test
    void stageEventsOutsideTheActiveCampaignRunAreIgnored() {
        RecordsService service = service();
        assertFalse(service.stageCleared("none", "c1"), "no active run");
        service.startRun("infinite", true);
        assertFalse(service.shotFired("infinite", "s1"), "Infinite Mode has no stages");
        assertFalse(service.stageCleared("infinite", "c2"), "Infinite Mode has no stages");
        service.startRun("campaign");
        assertFalse(service.stageCleared("other", "c3"), "another run's stage");
        assertFalse(service.stageCleared("campaign", " "), "blank event ID");
        service.abandonRun("campaign");
        assertFalse(service.stageCleared("campaign", "c4"), "abandoned run");
        assertNull(service.getUnlockTime(Achievement.STAGE_PIONEER));
        service.close();
    }

    @Test
    void ufoHunterNeedsTheSpecialShip() {
        RecordsService service = service();
        service.startRun("run");
        service.enemyDefeated("run", "regular-1", false);
        service.enemyDefeated("run", "regular-2");
        assertNull(service.getUnlockTime(Achievement.UFO_HUNTER));
        assertTrue(service.enemyDefeated("run", "bonus-1", true));
        assertNotNull(service.getUnlockTime(Achievement.UFO_HUNTER));
        service.close();
    }

    @Test
    void longHaulCountsOnlyInfiniteMode() {
        RecordsService service = service();
        service.startRun("campaign");
        service.activeDuration("campaign", 200000L);
        service.completeRun(new RunRecord("campaign", 10, 0, 200000L, 1000L));
        assertNull(service.getUnlockTime(Achievement.LONG_HAUL), "Campaign time does not count");

        service.startRun("infinite", true);
        service.activeDuration("infinite", RecordsService.LONG_HAUL_MILLIS - 1);
        assertNull(service.getUnlockTime(Achievement.LONG_HAUL), "119.999 s is not enough");
        service.activeDuration("infinite", RecordsService.LONG_HAUL_MILLIS);
        assertNotNull(service.getUnlockTime(Achievement.LONG_HAUL), "exactly 120 s");
        service.close();
    }

    @Test
    void longHaulIsCheckedOnTheLastFrameAtCompletion() {
        RecordsService service = service();
        service.startRun("infinite", true);
        service.activeDuration("infinite", RecordsService.LONG_HAUL_MILLIS - 1);
        service.completeRun(new RunRecord("infinite", 10, 0,
                RecordsService.LONG_HAUL_MILLIS, 1000L));
        assertNotNull(service.getUnlockTime(Achievement.LONG_HAUL));
        assertTrue(service.getCurrentRunUnlocks().contains(Achievement.LONG_HAUL));
        service.close();
    }

    @Test
    void styleAchievementsUnlockOnceAndSurviveARestart() {
        List<Achievement> style = Arrays.asList(Achievement.SHARPSHOOTER,
                Achievement.UNTOUCHABLE, Achievement.UFO_HUNTER, Achievement.STAGE_PIONEER);
        RecordsService first = service();
        first.startRun("one");
        playStage(first, "one", 20, 0, 0);
        first.enemyDefeated("one", "bonus", true);
        long[] times = new long[style.size()];
        for (int i = 0; i < times.length; i++)
            times[i] = first.getUnlockTime(style.get(i)).longValue();
        assertEquals(style.size(), first.getCurrentRunUnlocks().stream()
                .filter(style::contains).count(), "each unlock is listed once in the run summary");
        playStage(first, "one", 30, 0, 0);
        assertEquals(style.size(), first.getCurrentRunUnlocks().stream()
                .filter(style::contains).count(), "a second qualifying stage adds nothing");
        first.completeRun(new RunRecord("one", 100, 5, 30000L, 1000L));
        first.close();

        RecordsService restarted = service();
        restarted.startRun("two");
        playStage(restarted, "two", 20, 0, 0);
        restarted.enemyDefeated("two", "bonus", true);
        for (int i = 0; i < times.length; i++) {
            assertEquals(Long.valueOf(times[i]), restarted.getUnlockTime(style.get(i)),
                    style.get(i) + " keeps its first unlock time");
            assertFalse(restarted.getCurrentRunUnlocks().contains(style.get(i)));
        }
        restarted.close();
    }
}
