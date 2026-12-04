package records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SurvivalPacifistTest {
    @TempDir Path directory;

    @Test
    void onlyAZeroShotClearUnlocksAndPersistsTheTitle() throws Exception {
        Path profile = directory.resolve("profile.properties");
        RecordsService records = new RecordsService(profile);
        Long unlockedAt;
        try {
            assertEquals(List.of(Achievement.SURVIVAL_CHALLENGE),
                    records.completeSurvivalChallengeWithUnlocks(3));
            assertNull(records.getUnlockTime(Achievement.SURVIVAL_PACIFIST));
            assertTrue(records.completeSurvivalChallengeWithUnlocks(-1).isEmpty(),
                    "An unknown shot count never awards the title");
            assertEquals(List.of(Achievement.SURVIVAL_PACIFIST),
                    records.completeSurvivalChallengeWithUnlocks(0));
            unlockedAt = records.getUnlockTime(Achievement.SURVIVAL_PACIFIST);
            assertNotNull(unlockedAt);
            assertTrue(records.completeSurvivalChallengeWithUnlocks(0).isEmpty(), "Unlocks only once");
            assertEquals(0, records.getRecordCount());
            assertNull(records.pollNotification(), "Survival unlocks use the result screen, not the HUD queue");
        } finally {
            records.close();
        }

        String saved = Files.readString(profile);
        assertTrue(saved.contains("title.survival_pacifist.unlocked=" + unlockedAt));
        assertTrue(saved.contains("achievement.count=1"),
                "Only the standard achievement stays in the indexed list");
        RecordsService reloaded = new RecordsService(profile);
        try {
            assertEquals(unlockedAt, reloaded.getUnlockTime(Achievement.SURVIVAL_PACIFIST));
            assertTrue(reloaded.completeSurvivalChallengeWithUnlocks(0).isEmpty());
        } finally {
            reloaded.close();
        }
    }

    @Test
    void theHiddenTitleDoesNotCountTowardCompletionist() {
        assertTrue(Achievement.SURVIVAL_PACIFIST.isHidden());
        assertEquals(6, RecordsService.getCompletionistTarget());
    }

    @Test
    void unknownAchievementIdsFromNewerVersionsAreKeptInsteadOfRejected() throws Exception {
        Path profile = directory.resolve("profile.properties");
        Files.writeString(profile, "version=1\nrecord.count=0\nachievement.count=2\n"
                + "achievement.0.id=first_run\nachievement.0.unlocked=1000\n"
                + "achievement.1.id=from_a_newer_build\nachievement.1.unlocked=2000\n");
        RecordsService records = new RecordsService(profile);
        try {
            assertFalse(records.isWritesBlocked(), "The profile must not be treated as corrupt");
            assertEquals(Long.valueOf(1000L), records.getUnlockTime(Achievement.FIRST_RUN));
            records.completeSurvivalChallengeWithUnlocks(0);
        } finally {
            records.close();
        }
        String saved = Files.readString(profile);
        assertTrue(saved.contains("from_a_newer_build"), "Unknown IDs are written back on save");
    }

    @Test
    void aDamagedTitleTimeIsDroppedWithoutLosingTheProfile() throws Exception {
        Path profile = directory.resolve("profile.properties");
        Files.writeString(profile, "version=1\nrecord.count=0\nachievement.count=1\n"
                + "achievement.0.id=first_run\nachievement.0.unlocked=1000\n"
                + "title.survival_pacifist.unlocked=not-a-time\n");
        RecordsService records = new RecordsService(profile);
        try {
            assertFalse(records.isWritesBlocked());
            assertEquals(Long.valueOf(1000L), records.getUnlockTime(Achievement.FIRST_RUN));
            assertNull(records.getUnlockTime(Achievement.SURVIVAL_PACIFIST));
        } finally {
            records.close();
        }
    }
}
