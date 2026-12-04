package records;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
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
        GhostTrack track = session.getGhostTrack().orElseThrow();
        assertEquals(4, track.getSampleCount());
        assertEquals(350L, track.getDurationMillis());
        assertEquals(record.getRunId(), track.getRunId());
        assertEquals(record.getScore(), track.getFinalScore());
        assertArrayEquals(new int[] {10, 110, 210, 310},
                java.util.stream.IntStream.range(0, 4).map(track::getPosition).toArray());
        assertArrayEquals(new int[] {0, 20, 20, 20},
                java.util.stream.IntStream.range(0, 4).map(track::getScore).toArray());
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
        GhostTrack track = session.getGhostTrack().orElseThrow();
        assertEquals(3, track.getSampleCount());
        assertEquals(200L, track.getDurationMillis());
        assertEquals(40, track.getPosition(2));
        assertEquals(3, track.getScore(2));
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
            assertEquals("campaign-high", service.getGhost(RunMode.CAMPAIGN).orElseThrow().getRunId());
            assertEquals("infinite-low", service.getGhost(RunMode.INFINITE).orElseThrow().getRunId());
            complete(service, "campaign-new", RunMode.CAMPAIGN, 1001);
        } finally { service.close(); }
        RecordsService reopened = new RecordsService(profile);
        try {
            assertEquals(1001, reopened.getHighestScore(RunMode.CAMPAIGN).orElseThrow());
            assertEquals(10, reopened.getHighestScore(RunMode.INFINITE).orElseThrow());
            assertEquals("campaign-new", reopened.getGhost(RunMode.CAMPAIGN).orElseThrow().getRunId());
            complete(reopened, "after-restart", RunMode.CAMPAIGN, 1000);
            assertEquals("campaign-new", reopened.getGhost(RunMode.CAMPAIGN).orElseThrow().getRunId());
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
            assertTrue(service.completeRunWithComparison(recordFor(track), Optional.of(track)).isPresent());
            GhostTrack duplicate = track("one", RunMode.CAMPAIGN, 999);
            assertTrue(service.completeRunWithComparison(recordFor(duplicate), Optional.of(duplicate)).isEmpty());
            assertFalse(service.enemyDefeated("one", "late"));
            assertEquals(1, service.getRecordCount());
            assertEquals(100, service.getGhost(RunMode.CAMPAIGN).orElseThrow().getFinalScore());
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
        Path ghost = new GhostStore(directory).fileFor(GhostTrack.Mode.CAMPAIGN);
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

    @Test void sharedPropertiesFormatRoundTripsAndKeepsInvalidFiles() throws Exception {
        GhostStore store = new GhostStore(directory);
        GhostTrack.Mode mode = GhostTrack.Mode.INFINITE;
        assertTrue(store.load(mode).isEmpty());
        store.save(track("old", RunMode.INFINITE, 100));
        store.save(track("new", RunMode.INFINITE, 200));
        Path file = directory.resolve("ghost-infinite.properties");
        assertEquals(file, store.fileFor(mode));
        java.util.Properties entries = new java.util.Properties();
        try (var reader = Files.newBufferedReader(file)) {
            entries.load(reader);
        }
        assertEquals("infinite", entries.getProperty("mode"));
        assertEquals("20,200", entries.getProperty("sample.1"));
        assertEquals(200, store.load(mode).orElseThrow().getFinalScore());
        byte[] invalid = {0, 0, 0};
        Files.write(file, invalid);
        assertTrue(store.load(mode).isEmpty());
        assertArrayEquals(invalid, Files.readAllBytes(file));
    }

    @Test void writeFailureLeavesNormalRecordsUsable() throws Exception {
        Path profile = directory.resolve("profile");
        GhostStore store = new GhostStore(directory, (source, target) -> {
            throw new java.io.IOException("Simulated ghost replacement failure.");
        });
        RecordsService service = new RecordsService(profile, store);
        complete(service, "one", RunMode.CAMPAIGN, 20);
        service.close();
        assertTrue(Files.isRegularFile(profile));
        assertNotNull(service.getGhostWarning());
        assertEquals(1, new ProfileStore(profile).load().getRecords().size());
    }

    @Test void emptyOrOversizedGhostFilesStayOffTheHudAndRemainOnDisk() throws Exception {
        GhostStore store = new GhostStore(directory);
        GhostTrack.Mode mode = GhostTrack.Mode.CAMPAIGN;
        Path file = store.fileFor(mode);
        Files.writeString(file, "version=1\nmode=campaign\nrun.id=empty\nfinal.score=10\n"
                + "interval.ms=100\nsample.count=0\n");
        byte[] emptyTrack = Files.readAllBytes(file);
        Path profile = directory.resolve("profile");
        RecordsService empty = new RecordsService(profile);
        try {
            assertTrue(empty.getGhost(RunMode.CAMPAIGN).isEmpty());
            assertNotNull(empty.getGhostWarning());
        } finally { empty.close(); }
        assertArrayEquals(emptyTrack, Files.readAllBytes(file));
        Files.writeString(file, "#".repeat(4 * 1024 * 1024));
        RecordsService oversized = new RecordsService(profile);
        try {
            assertTrue(oversized.getGhost(RunMode.CAMPAIGN).isEmpty());
            assertTrue(oversized.getGhostWarning().contains("size limit"));
        } finally { oversized.close(); }
        assertEquals(4L * 1024 * 1024, Files.size(file));
    }

    @Test void propertiesAtTheSharedSizeLimitRemainUsableThroughTheService() throws Exception {
        GhostStore store = new GhostStore(directory);
        GhostTrack track = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "padded", 10,
                new int[] {20}, new int[] {0});
        store.save(track);
        Path file = store.fileFor(track.getMode());
        String text = Files.readString(file);
        Files.writeString(file, text + "#" + "x".repeat((int) GhostStore.MAX_FILE_BYTES - text.length() - 1));
        assertEquals(GhostStore.MAX_FILE_BYTES, Files.size(file));
        RecordsService service = new RecordsService(directory.resolve("profile"));
        try {
            assertEquals(Optional.of(track), service.getGhost(RunMode.CAMPAIGN));
            assertNull(service.getGhostWarning());
        } finally { service.close(); }
    }

    @Test void readsBinaryPreviewUntilTheFirstNewPropertiesRecording() throws Exception {
        Path profile = directory.resolve("profile");
        Path legacy = directory.resolve("profile.ghost-CAMPAIGN.bin");
        try (var out = new java.io.DataOutputStream(Files.newOutputStream(legacy))) {
            out.writeInt(0x47485331);
            out.writeUTF("CAMPAIGN");
            out.writeUTF("legacy");
            out.writeInt(100);
            out.writeInt(1);
            out.writeLong(100);
            out.writeLong(1);
            out.writeInt(2);
            out.writeLong(0);
            out.writeInt(10);
            out.writeInt(0);
            out.writeLong(100);
            out.writeInt(20);
            out.writeInt(100);
        }
        byte[] original = Files.readAllBytes(legacy);
        RecordsService service = new RecordsService(profile);
        try {
            GhostTrack old = service.getGhost(RunMode.CAMPAIGN).orElseThrow();
            assertEquals("legacy", old.getRunId());
            assertEquals(20, old.getPosition(1));
            complete(service, "lower", RunMode.CAMPAIGN, 99);
            complete(service, "new-best", RunMode.CAMPAIGN, 110);
        } finally { service.close(); }
        GhostStore store = new GhostStore(directory);
        Path newFile = store.fileFor(GhostTrack.Mode.CAMPAIGN);
        assertEquals("new-best", store.load(GhostTrack.Mode.CAMPAIGN).orElseThrow().getRunId());
        Files.writeString(newFile, "broken");
        RecordsService reopened = new RecordsService(profile);
        try {
            assertTrue(reopened.getGhost(RunMode.CAMPAIGN).isEmpty());
        } finally { reopened.close(); }
        assertArrayEquals(original, Files.readAllBytes(legacy));
    }

    @Test void rejectsMalformedSamplesAndMismatchedRecord() throws Exception {
        GhostRecorder recorder = new GhostRecorder();
        assertThrows(IllegalArgumentException.class, () -> recorder.sample(100, 1, 1));
        recorder.sample(0, 10, 0);
        recorder.sample(100, 20, 0);
        assertThrows(IllegalArgumentException.class, () -> recorder.sample(99, 20, 0));
        assertThrows(IllegalArgumentException.class, () -> recorder.sample(100, -1, 1));
        RunRecord run = recordFor(track("one", RunMode.INFINITE, 10));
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
            assertTrue(service.completeRunWithComparison(recordFor(track), Optional.of(track)).isEmpty());
            assertEquals(0, service.getRecordCount());
            assertTrue(service.getGhost(RunMode.INFINITE).isEmpty());
        } finally { service.close(); }
    }

    @Test void validGhostRetainsModeBestWhenProfileSaveWasUnavailable() throws Exception {
        Path profile = directory.resolve("profile");
        new GhostStore(directory).save(track("saved", RunMode.CAMPAIGN, 100));
        RecordsService service = new RecordsService(profile);
        try {
            complete(service, "lower", RunMode.CAMPAIGN, 10);
            assertEquals("saved", service.getGhost(RunMode.CAMPAIGN).orElseThrow().getRunId());
        } finally { service.close(); }
    }

    @Test void veryLongRunDisablesGhostWithoutPreventingNormalCompletion() {
        RunSession session = new RunSession("long", RunMode.INFINITE);
        session.startActiveSegment(0);
        session.sampleGhost(0, 10, 0);
        long endMillis = GhostTrack.MAX_SAMPLES * GhostTrack.SAMPLE_INTERVAL_MILLIS;
        session.sampleGhost(ns(endMillis), 20, 10);
        session.stopActiveSegment(ns(endMillis));
        assertEquals(endMillis, session.finish(10, 0, 1).getActiveDurationMillis());
        assertTrue(session.getGhostTrack().isEmpty());
    }

    private static void complete(RecordsService service, String id, RunMode mode, int score) {
        service.startRun(id);
        GhostTrack track = track(id, mode, score);
        assertTrue(service.completeRunWithComparison(recordFor(track), Optional.of(track)).isPresent());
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

    private static RunRecord recordFor(final GhostTrack track) {
        return new RunRecord(track.getRunId(), track.getFinalScore(), 1, 100, 1,
                RunMode.valueOf(track.getMode().name()));
    }

    private static long ns(long millis) { return TimeUnit.MILLISECONDS.toNanos(millis); }
}
