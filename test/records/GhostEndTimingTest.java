package records;

import static org.junit.jupiter.api.Assertions.*;

import java.io.DataOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GhostEndTimingTest {
    @TempDir Path directory;

    @Test void aRunEndingBetweenSamplesKeepsItsSampleScoreUntilTheRealEnd() {
        GhostTrack track = recorded(175);
        assertEquals(175L, track.getDurationMillis());
        assertFalse(track.isFinishedAt(101));
        assertEquals(100, track.scoreAt(101));
        assertFalse(track.isFinishedAt(174));
        assertEquals(100, track.scoreAt(174));
        assertTrue(track.isFinishedAt(175));
        assertEquals(150, track.scoreAt(175));
    }

    @Test void aRunEndingOnASampleBoundaryUsesItsFinalScoreAtThatBoundary() {
        GhostTrack track = recorded(200);
        assertFalse(track.isFinishedAt(199));
        assertEquals(100, track.scoreAt(199));
        assertTrue(track.isFinishedAt(200));
        assertEquals(150, track.scoreAt(200));
    }

    @Test void aRunShorterThanOneIntervalDoesNotFinishAfterItsFirstMillisecond() {
        GhostTrack track = recorded(75);
        assertEquals(75L, track.getDurationMillis());
        assertFalse(track.isFinishedAt(1));
        assertEquals(0, track.scoreAt(74));
        assertTrue(track.isFinishedAt(75));
        assertEquals(150, track.scoreAt(75));
    }

    @Test void aZeroDurationRunIsFinishedAtTimeZero() {
        GhostTrack track = recorded(0);
        assertFalse(track.isFinishedAt(-1));
        assertTrue(track.isFinishedAt(0));
        assertEquals(150, track.scoreAt(0));
    }

    @Test void propertiesRoundTripPreservesTheActualEndTime() throws Exception {
        GhostStore store = new GhostStore(directory);
        try {
            GhostTrack original = recorded(175);
            store.save(original);
            GhostTrack loaded = store.load(GhostTrack.Mode.CAMPAIGN).orElseThrow();
            assertEquals(original, loaded);
            assertEquals(175L, loaded.getDurationMillis());
            assertFalse(loaded.isFinishedAt(174));
            assertEquals(100, loaded.scoreAt(174));
            assertTrue(loaded.isFinishedAt(175));
            assertEquals(150, loaded.scoreAt(175));
        } finally { store.close(); }
    }

    @Test void binaryPreviewPreservesTheActualDurationAlreadyStoredInItsHeader() throws Exception {
        Path profile = directory.resolve("profile");
        Path file = directory.resolve("profile.ghost-CAMPAIGN.bin");
        try (var out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(0x47485331);
            out.writeUTF("CAMPAIGN");
            out.writeUTF("preview");
            out.writeInt(150);
            out.writeInt(1);
            out.writeLong(175);
            out.writeLong(1);
            out.writeInt(2);
            out.writeLong(0); out.writeInt(10); out.writeInt(0);
            out.writeLong(100); out.writeInt(20); out.writeInt(100);
        }
        GhostTrack loaded = LegacyGhostReader.read(profile, RunMode.CAMPAIGN);
        assertEquals(175L, loaded.getDurationMillis());
        assertFalse(loaded.isFinishedAt(174));
        assertEquals(100, loaded.scoreAt(174));
        assertTrue(loaded.isFinishedAt(175));
        assertEquals(150, loaded.scoreAt(175));
    }

    @Test void bothModesKeepTheExactBoundaryAfterCompletionAndRestart() throws Exception {
        Path profile = directory.resolve("profile");
        RecordsService service = new RecordsService(profile);
        try {
            for (RunMode mode : new RunMode[] {RunMode.CAMPAIGN, RunMode.INFINITE}) {
                RunSession session = new RunSession("restart-" + mode, mode);
                session.startActiveSegment(0);
                session.sampleGhost(0, 10, 0);
                session.sampleGhost(TimeUnit.MILLISECONDS.toNanos(100), 20, 100);
                session.stopActiveSegment(TimeUnit.MILLISECONDS.toNanos(175));
                RunRecord record = session.finish(150, 1, 1);
                service.startRun(record.getRunId());
                assertTrue(service.completeRunWithComparison(record, session.getGhostTrack()).isPresent());
            }
        } finally { service.close(); }
        RecordsService restored = new RecordsService(profile);
        try {
            for (RunMode mode : new RunMode[] {RunMode.CAMPAIGN, RunMode.INFINITE}) {
                GhostTrack track = restored.getGhost(mode).orElseThrow();
                assertTrue(track.hasExactDuration());
                assertEquals(175L, track.getDurationMillis());
                assertFalse(track.isFinishedAt(174));
                assertEquals(100, track.scoreAt(174));
                assertTrue(track.isFinishedAt(175));
                assertEquals(150, track.scoreAt(175));
            }
        } finally { restored.close(); }
    }

    @Test void legacyPropertiesRemainReadableAndUntouchedWithoutInventingAnExactEnd() throws Exception {
        GhostStore store = new GhostStore(directory);
        try {
            Path file = store.fileFor(GhostTrack.Mode.CAMPAIGN);
            Files.writeString(file, legacyProperties());
            byte[] original = Files.readAllBytes(file);
            GhostTrack legacy = store.load(GhostTrack.Mode.CAMPAIGN).orElseThrow();
            assertFalse(legacy.hasExactDuration());
            assertEquals(100L, legacy.getDurationMillis());
            assertFalse(legacy.isFinishedAt(100));
            assertTrue(legacy.isFinishedAt(101));
            assertArrayEquals(original, Files.readAllBytes(file));
        } finally { store.close(); }
    }

    @Test void invalidDurationDisablesOnlyTheGhostAndPreservesItsFile() throws Exception {
        GhostStore store = new GhostStore(directory);
        try {
            Path file = store.fileFor(GhostTrack.Mode.CAMPAIGN);
            for (String duration : new String[] {"-1", "99", "not-a-number"}) {
                Files.writeString(file, legacyProperties() + "duration.ms=" + duration + "\n");
                byte[] original = Files.readAllBytes(file);
                assertTrue(store.load(GhostTrack.Mode.CAMPAIGN).isEmpty(), duration);
                assertArrayEquals(original, Files.readAllBytes(file));
            }
        } finally { store.close(); }
    }

    @Test void exactDurationMustIncludeEverySampleAndMatchTheCompletedRecord() {
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack(GhostTrack.Mode.CAMPAIGN,
                "invalid", 150, -1L, new int[] {10}, new int[] {0}));
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack(GhostTrack.Mode.CAMPAIGN,
                "invalid", 150, 99L, new int[] {10, 20}, new int[] {0, 100}));
        GhostTrack track = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "mismatch", 150,
                174L, new int[] {10, 20}, new int[] {0, 100});
        RecordsService service = new RecordsService(directory.resolve("profile"));
        try {
            service.startRun("mismatch");
            RunRecord record = new RunRecord("mismatch", 150, 1, 175, 1, RunMode.CAMPAIGN);
            assertThrows(IllegalArgumentException.class,
                    () -> service.completeRunWithComparison(record, Optional.of(track)));
            assertEquals(0, service.getRecordCount());
            assertTrue(service.getGhost(RunMode.CAMPAIGN).isEmpty());
        } finally { service.close(); }
    }

    @Test void exactDurationIsPartOfTrackIdentity() {
        GhostTrack first = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "identity", 150,
                175L, new int[] {10, 20}, new int[] {0, 100});
        GhostTrack same = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "identity", 150,
                175L, new int[] {10, 20}, new int[] {0, 100});
        GhostTrack later = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "identity", 150,
                176L, new int[] {10, 20}, new int[] {0, 100});
        assertEquals(first, same);
        assertEquals(first.hashCode(), same.hashCode());
        assertNotEquals(first, later);
    }

    private static String legacyProperties() {
        return "version=1\nmode=campaign\nrun.id=legacy\nfinal.score=150\ninterval.ms=100\n"
                + "sample.count=2\nsample.0=10,0\nsample.1=20,100\n";
    }

    private static GhostTrack recorded(final long endMillis) {
        RunSession session = new RunSession("timing-" + endMillis, RunMode.CAMPAIGN);
        session.startActiveSegment(0);
        session.sampleGhost(0, 10, 0);
        if (endMillis >= 100) session.sampleGhost(TimeUnit.MILLISECONDS.toNanos(100), 20, 100);
        if (endMillis >= 200) session.sampleGhost(TimeUnit.MILLISECONDS.toNanos(200), 30, 140);
        session.stopActiveSegment(TimeUnit.MILLISECONDS.toNanos(endMillis));
        session.finish(150, 1, 1);
        return session.getGhostTrack().orElseThrow();
    }
}
