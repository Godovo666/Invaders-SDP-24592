package records;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GhostRecordingTest {
    @TempDir Path directory;

    @Test void samplesAtFixedIntervalsAndInterpolatesLateFrames() {
        RunSession session = new RunSession("sampling", RunMode.CAMPAIGN);
        session.sampleGhost(ns(500), 99, 99); // countdown: ignored
        session.startActiveSegment(ns(1000));
        session.sampleGhost(ns(1000), 10, 0);
        session.sampleGhost(ns(1099), 109, 10);
        session.sampleGhost(ns(1100), 110, 20);
        session.sampleGhost(ns(1350), 360, 30);
        session.stopActiveSegment(ns(1350));
        RunRecord record = session.finish(40, 2, 1);
        List<GhostTrack.Sample> samples = session.getGhostTrack().orElseThrow().getSamples();
        assertEquals(List.of(0L, 100L, 200L, 300L), samples.stream().map(GhostTrack.Sample::activeMillis).toList());
        assertEquals(List.of(10, 110, 210, 310), samples.stream().map(GhostTrack.Sample::x).toList());
        assertEquals(List.of(0, 20, 20, 20), samples.stream().map(GhostTrack.Sample::score).toList());
        assertSame(record, session.getGhostTrack().orElseThrow().getRun());
        assertThrows(UnsupportedOperationException.class, () -> samples.clear());
    }

    @Test void excludesPauseAndEndingAndKeepsTheSameTimelineAcrossStages() {
        RunSession session = new RunSession("pause", RunMode.CAMPAIGN);
        session.startActiveSegment(0);
        session.sampleGhost(0, 10, 0);
        session.sampleGhost(ns(100), 20, 1);
        session.stopActiveSegment(ns(150));
        session.sampleGhost(ns(5150), 999, 999);
        session.startActiveSegment(ns(5150));
        session.sampleGhost(ns(5150), 30, 2);
        session.sampleGhost(ns(5200), 40, 3);
        session.stopActiveSegment(ns(5200));
        session.sampleGhost(ns(9000), 999, 999);
        session.finish(3, 0, 1);
        session.sampleGhost(ns(10000), 999, 999);
        List<GhostTrack.Sample> samples = session.getGhostTrack().orElseThrow().getSamples();
        assertEquals(3, samples.size());
        assertEquals(new GhostTrack.Sample(200, 40, 3), samples.get(2));
    }

    @Test void pauseTimingAndCompletionAreIdempotent() {
        RunSession session = new RunSession("one", RunMode.INFINITE);
        session.startActiveSegment(0);
        session.sampleGhost(0, 0, 0);
        session.stopActiveSegment(ns(10000));
        session.stopActiveSegment(ns(15000));
        session.startActiveSegment(ns(15000));
        session.startActiveSegment(ns(18000));
        session.stopActiveSegment(ns(25000));
        RunRecord record = session.finish(50, 1, 1);
        assertEquals(20000, record.getActiveDurationMillis());
        assertSame(record, session.finish(999, 999, 999));
        assertNotEquals(session.getRunId(), new RunSession("two").getRunId());
    }

    @Test void doesNotSubmitBeforeCompletionOrForLegacySessions() {
        RunSession unfinished = new RunSession("quit", RunMode.INFINITE);
        unfinished.startActiveSegment(0);
        unfinished.sampleGhost(0, 10, 0);
        assertTrue(unfinished.getGhostTrack().isEmpty());
        RunSession legacy = new RunSession("legacy");
        legacy.startActiveSegment(0);
        legacy.sampleGhost(0, 10, 0);
        legacy.stopActiveSegment(0);
        legacy.finish(10, 0, 1);
        assertTrue(legacy.getGhostTrack().isEmpty());
    }

    @Test void replacesOnlyOnStrictModeHighScoreAndPersistsModeMetadata() throws Exception {
        Path profile = directory.resolve("profile.properties");
        RecordsService service = new RecordsService(profile);
        try {
            complete(service, "campaign-high", RunMode.CAMPAIGN, 1000);
            complete(service, "infinite-low", RunMode.INFINITE, 10);
            complete(service, "campaign-tie", RunMode.CAMPAIGN, 1000);
            complete(service, "campaign-lower", RunMode.CAMPAIGN, 999);
            assertEquals("campaign-high", service.getGhost(RunMode.CAMPAIGN).orElseThrow().getRun().getRunId());
            assertEquals("infinite-low", service.getGhost(RunMode.INFINITE).orElseThrow().getRun().getRunId());
            complete(service, "campaign-new", RunMode.CAMPAIGN, 1001);
        } finally { service.close(); }
        RecordsService reopened = new RecordsService(profile);
        try {
            assertEquals(1001, reopened.getHighestScore(RunMode.CAMPAIGN).orElseThrow());
            assertEquals(10, reopened.getHighestScore(RunMode.INFINITE).orElseThrow());
            assertEquals("campaign-new", reopened.getGhost(RunMode.CAMPAIGN).orElseThrow().getRun().getRunId());
            complete(reopened, "after-restart", RunMode.CAMPAIGN, 1000);
            assertEquals("campaign-new", reopened.getGhost(RunMode.CAMPAIGN).orElseThrow().getRun().getRunId());
        } finally { reopened.close(); }
    }

    @Test void duplicateCompletionCannotReplaceGhostAndLateEventsAreIgnored() throws Exception {
        RecordsService service = new RecordsService(directory.resolve("profile"));
        try {
            service.startRun("one");
            assertTrue(service.enemyDefeated("one", "enemy"));
            assertFalse(service.enemyDefeated("one", "enemy"));
            assertFalse(service.enemyDefeated("other", "enemy2"));
            GhostTrack track = track("one", RunMode.CAMPAIGN, 100);
            assertTrue(service.completeRunWithComparison(track.getRun(), Optional.of(track)).isPresent());
            GhostTrack duplicate = track("one", RunMode.CAMPAIGN, 999);
            assertTrue(service.completeRunWithComparison(duplicate.getRun(), Optional.of(duplicate)).isEmpty());
            assertFalse(service.enemyDefeated("one", "late"));
            assertEquals(1, service.getRecordCount());
            assertEquals(100, service.getGhost(RunMode.CAMPAIGN).orElseThrow().getRun().getScore());
            service.startRun("quit");
            service.abandonRun("quit");
            assertFalse(service.enemyDefeated("quit", "late"));
            assertEquals(1, service.getRecordCount());
        } finally { service.close(); }
    }

    @Test void oldProfilesLoadWithoutGuessingTheirMode() throws Exception {
        Path profile = directory.resolve("old-profile");
        Files.writeString(profile, "version=1\nrecord.count=1\nrecord.0.id=old\nrecord.0.score=9999\n"
                + "record.0.enemies=1\nrecord.0.duration=100\nrecord.0.completed=1\nachievement.count=0\n");
        RecordsService service = new RecordsService(profile);
        try {
            assertEquals(9999, service.getHighestScore());
            assertTrue(service.getHighestScore(RunMode.CAMPAIGN).isEmpty());
            complete(service, "first-known-mode", RunMode.CAMPAIGN, 10);
            assertTrue(service.getGhost(RunMode.CAMPAIGN).isPresent());
            assertEquals(9999, service.getHighestScore());
        } finally { service.close(); }
    }

    @Test void corruptGhostDoesNotAffectProfileOrAllowLowerScoreReplacement() throws Exception {
        Path profile = directory.resolve("profile");
        RecordsService service = new RecordsService(profile);
        complete(service, "best", RunMode.CAMPAIGN, 100);
        service.close();
        Path ghost = new GhostStore(profile).path(RunMode.CAMPAIGN);
        Files.writeString(ghost, "broken");
        RecordsService reopened = new RecordsService(profile);
        try {
            assertFalse(reopened.isWritesBlocked());
            assertNotNull(reopened.getGhostWarning());
            assertTrue(reopened.getGhost(RunMode.CAMPAIGN).isEmpty());
            complete(reopened, "lower", RunMode.CAMPAIGN, 99);
            assertTrue(reopened.getGhost(RunMode.CAMPAIGN).isEmpty());
            assertEquals(2, reopened.getRecordCount());
        } finally { reopened.close(); }
        assertEquals("broken", Files.readString(ghost));
    }

    @Test void ghostStoreValidatesRoundTripsAndKeepsPreviousRecording() throws Exception {
        GhostStore store = new GhostStore(directory.resolve("profile"));
        assertTrue(store.load(RunMode.INFINITE).isEmpty());
        store.write(track("old", RunMode.INFINITE, 100));
        byte[] old = Files.readAllBytes(store.path(RunMode.INFINITE));
        store.write(track("new", RunMode.INFINITE, 200));
        assertArrayEquals(old, Files.readAllBytes(Path.of(store.path(RunMode.INFINITE) + ".bak")));
        assertEquals(200, store.load(RunMode.INFINITE).orElseThrow().getRun().getScore());
        Files.write(store.path(RunMode.INFINITE), new byte[] {0, 0, 0});
        assertThrows(java.io.IOException.class, () -> store.load(RunMode.INFINITE));
        assertArrayEquals(old, Files.readAllBytes(Path.of(store.path(RunMode.INFINITE) + ".bak")));
    }

    @Test void writeFailureLeavesNormalRecordsUsable() throws Exception {
        Path profile = directory.resolve("profile");
        GhostStore store = new GhostStore(profile);
        Files.createDirectory(store.path(RunMode.CAMPAIGN));
        RecordsService service = new RecordsService(profile);
        complete(service, "one", RunMode.CAMPAIGN, 20);
        service.close();
        assertTrue(Files.isRegularFile(profile));
        assertNotNull(service.getGhostWarning());
        assertEquals(1, new ProfileStore(profile).load().getRecords().size());
    }

    @Test void backupFailurePreservesPrimaryAndCorruptReplacementIsQuarantined() throws Exception {
        GhostStore store = new GhostStore(directory.resolve("profile"));
        store.write(track("old", RunMode.CAMPAIGN, 10));
        Path primary = store.path(RunMode.CAMPAIGN);
        byte[] old = Files.readAllBytes(primary);
        Path backup = Path.of(primary + ".bak");
        Files.createDirectory(backup);
        Files.writeString(backup.resolve("blocker"), "keep");
        assertThrows(java.io.IOException.class, () -> store.write(track("new", RunMode.CAMPAIGN, 20)));
        assertArrayEquals(old, Files.readAllBytes(primary));
        assertEquals("keep", Files.readString(backup.resolve("blocker")));
        Files.writeString(primary, "corrupt input");
        store.write(track("recovered", RunMode.CAMPAIGN, 30));
        assertEquals(30, store.load(RunMode.CAMPAIGN).orElseThrow().getRun().getScore());
        try (var paths = Files.list(directory)) {
            Path quarantined = paths.filter(path -> path.getFileName().toString().contains(".corrupt-")).findFirst().orElseThrow();
            assertEquals("corrupt input", Files.readString(quarantined));
        }
    }

    @Test void rejectsMalformedSamplesAndMismatchedRecord() throws Exception {
        GhostRecorder recorder = new GhostRecorder();
        assertThrows(IllegalArgumentException.class, () -> recorder.sample(100, 1, 1));
        recorder.sample(0, 10, 0);
        recorder.sample(100, 20, 0);
        assertThrows(IllegalArgumentException.class, () -> recorder.sample(99, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack.Sample(1, 1, 1));
        RunRecord run = track("one", RunMode.INFINITE, 10).getRun();
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack(run,
                List.of(new GhostTrack.Sample(100, 10, 10))));
        RecordsService service = new RecordsService(directory.resolve("profile"));
        try {
            assertThrows(IllegalArgumentException.class, () -> service.completeRunWithComparison(run,
                    Optional.of(track("different", RunMode.INFINITE, 10))));
            assertEquals(0, service.getRecordCount());
        } finally { service.close(); }
    }

    @Test void abandonedSessionCannotSubmitEvenIfCallerFinishesIt() {
        RecordsService service = new RecordsService(directory.resolve("profile"));
        try {
            service.startRun("quit");
            GhostTrack track = track("quit", RunMode.INFINITE, 100);
            service.abandonRun("quit");
            assertTrue(service.completeRunWithComparison(track.getRun(), Optional.of(track)).isEmpty());
            assertEquals(0, service.getRecordCount());
            assertTrue(service.getGhost(RunMode.INFINITE).isEmpty());
        } finally { service.close(); }
    }

    @Test void validGhostRetainsModeBestWhenProfileSaveWasUnavailable() throws Exception {
        Path profile = directory.resolve("profile");
        new GhostStore(profile).write(track("saved", RunMode.CAMPAIGN, 100));
        RecordsService service = new RecordsService(profile);
        try {
            complete(service, "lower", RunMode.CAMPAIGN, 10);
            assertEquals("saved", service.getGhost(RunMode.CAMPAIGN).orElseThrow().getRun().getRunId());
        } finally { service.close(); }
    }

    @Test void veryLongRunDisablesGhostWithoutPreventingNormalCompletion() {
        RunSession session = new RunSession("long", RunMode.INFINITE);
        session.startActiveSegment(0);
        session.sampleGhost(0, 10, 0);
        long endMillis = GhostTrack.MAX_SAMPLES * GhostTrack.INTERVAL_MILLIS;
        session.sampleGhost(ns(endMillis), 20, 10);
        session.stopActiveSegment(ns(endMillis));
        assertEquals(endMillis, session.finish(10, 0, 1).getActiveDurationMillis());
        assertTrue(session.getGhostTrack().isEmpty());
    }

    private static void complete(RecordsService service, String id, RunMode mode, int score) {
        service.startRun(id);
        GhostTrack track = track(id, mode, score);
        assertTrue(service.completeRunWithComparison(track.getRun(), Optional.of(track)).isPresent());
    }

    private static GhostTrack track(String id, RunMode mode, int score) {
        RunSession session = new RunSession(id, mode);
        session.startActiveSegment(0);
        session.sampleGhost(0, 10, 0);
        session.sampleGhost(ns(100), 20, score);
        session.stopActiveSegment(ns(100));
        session.finish(score, 1, 1);
        return session.getGhostTrack().orElseThrow();
    }

    private static long ns(long millis) { return TimeUnit.MILLISECONDS.toNanos(millis); }
}
