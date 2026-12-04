package records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** KAN-29/KAN-30: profile version 2 (stage records from #32), version 1 migration, and unknown achievement IDs. */
class ProfileMigrationTest {
    @TempDir
    Path directory;

    private Path profile() {
        return this.directory.resolve("profile.properties");
    }

    private void writeProfile(final String... lines) throws IOException {
        Files.write(profile(), Arrays.asList(lines), StandardCharsets.UTF_8);
    }

    private Properties savedProfile() throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(profile(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    /** Forces one save without changing what the profile already holds. */
    private static void saveOnce(final RecordsService service) {
        service.startRun("trigger");
        service.completeRun(new RunRecord("trigger", 1, 0, 1L, 9000L));
        service.close();
    }

    @Test
    void versionOneProfileLoadsAndIsSavedAsVersionTwo() throws IOException {
        writeProfile("version=1", "record.count=1",
                "record.0.id=old", "record.0.score=700", "record.0.enemies=12",
                "record.0.duration=45000", "record.0.completed=1000",
                "achievement.count=1",
                "achievement.0.id=first_run", "achievement.0.unlocked=1000");
        RecordsService service = new RecordsService(profile());
        assertFalse(service.isWritesBlocked(), "a version 1 profile is valid: " + service.getSaveError());
        assertEquals(700, service.getHighestScore());
        assertTrue(service.getTopRuns().get(0).getStages().isEmpty(), "version 1 has no stage data");
        assertEquals(Long.valueOf(1000L), service.getUnlockTime(Achievement.FIRST_RUN));
        saveOnce(service);

        Properties saved = savedProfile();
        assertEquals("2", saved.getProperty("version"));
        RecordsService restarted = new RecordsService(profile());
        assertEquals(2, restarted.getRecordCount());
        assertEquals(700, restarted.getHighestScore(), "old records survive the migration");
        assertEquals(Long.valueOf(1000L), restarted.getUnlockTime(Achievement.FIRST_RUN),
                "old unlock time survives the migration");
        restarted.close();
    }

    @Test
    void unknownAchievementIdsAreKeptNotTreatedAsCorrupt() throws IOException {
        writeProfile("version=2", "record.count=0", "achievement.count=2",
                "achievement.0.id=from_a_newer_build", "achievement.0.unlocked=500",
                "achievement.1.id=first_enemy", "achievement.1.unlocked=600");
        RecordsService service = new RecordsService(profile());
        assertFalse(service.isWritesBlocked(), "unknown IDs do not block the profile");
        assertEquals(Long.valueOf(600L), service.getUnlockTime(Achievement.FIRST_ENEMY));
        saveOnce(service);

        Properties saved = savedProfile();
        boolean kept = false;
        for (String key : saved.stringPropertyNames())
            if (key.endsWith(".id") && "from_a_newer_build".equals(saved.getProperty(key)))
                kept = true;
        assertTrue(kept, "the unknown ID is written back");
    }

    @Test
    void moreAchievementsThanThisBuildKnowsAreAccepted() throws IOException {
        int count = Achievement.values().length + 3;
        String[] lines = new String[3 + count * 2];
        lines[0] = "version=2";
        lines[1] = "record.count=0";
        lines[2] = "achievement.count=" + count;
        for (int i = 0; i < count; i++) {
            lines[3 + i * 2] = "achievement." + i + ".id=future_" + i;
            lines[4 + i * 2] = "achievement." + i + ".unlocked=" + (100 + i);
        }
        writeProfile(lines);
        RecordsService service = new RecordsService(profile());
        assertFalse(service.isWritesBlocked(), service.getSaveError());
        service.close();
    }

    @Test
    void stageRecordsRoundTripInVersionTwo() {
        RecordsService service = new RecordsService(profile());
        List<StageRecord> stages = Arrays.asList(new StageRecord(1, 31000L, 25, 21, 30),
                new StageRecord(2, 42000L, 40, 18, 28));
        service.startRun("staged");
        service.completeRun(new RunRecord("staged", 900, 58, 73000L, 1000L,
                RunMode.CAMPAIGN, stages));
        service.close();

        RecordsService restarted = new RecordsService(profile());
        List<StageRecord> loaded = restarted.getTopRuns().get(0).getStages();
        assertEquals(2, loaded.size());
        for (int i = 0; i < stages.size(); i++) {
            StageRecord expected = stages.get(i);
            StageRecord actual = loaded.get(i);
            assertEquals(expected.getStageNumber(), actual.getStageNumber());
            assertEquals(expected.getActiveDurationMillis(), actual.getActiveDurationMillis());
            assertEquals(expected.getShotsFired(), actual.getShotsFired());
            assertEquals(expected.getShotsHit(), actual.getShotsHit());
            assertEquals(expected.getEnemiesDefeated(), actual.getEnemiesDefeated());
        }
        restarted.close();
    }

    @Test
    void invalidVersionTwoDataIsStillProtected() throws IOException {
        writeProfile("version=2", "record.count=1",
                "record.0.id=bad", "record.0.score=1", "record.0.enemies=0",
                "record.0.duration=1", "record.0.completed=1",
                "record.0.stage.count=1", "record.0.stage.0.number=1",
                "record.0.stage.0.duration=-5", "record.0.stage.0.shots=1",
                "record.0.stage.0.hits=1", "record.0.stage.0.enemies=1",
                "achievement.count=0");
        RecordsService service = new RecordsService(profile());
        assertTrue(service.isWritesBlocked(), "negative stage time is invalid");
        service.close();
    }

    @Test
    void duplicateAchievementIdsAndUnknownVersionsAreStillRejected() throws IOException {
        writeProfile("version=2", "record.count=0", "achievement.count=2",
                "achievement.0.id=first_run", "achievement.0.unlocked=1",
                "achievement.1.id=first_run", "achievement.1.unlocked=2");
        RecordsService duplicate = new RecordsService(profile());
        assertTrue(duplicate.isWritesBlocked(), "duplicate IDs are invalid");
        duplicate.close();

        Path other = this.directory.resolve("future.properties");
        Files.write(other, Arrays.asList("version=3", "record.count=0", "achievement.count=0"),
                StandardCharsets.UTF_8);
        RecordsService future = new RecordsService(other);
        assertTrue(future.isWritesBlocked(), "an unknown profile version is not overwritten");
        assertNotNull(future.getSaveError());
        future.close();
    }
}
