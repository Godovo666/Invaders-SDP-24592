package records;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GhostBestValidityTest {
    @TempDir Path directory;

    @ParameterizedTest
    @EnumSource(value = RunMode.class, names = { "CAMPAIGN", "INFINITE" })
    void recordingOverflowDisablesTheOldGhostAcrossRestartUntilANewBest(final RunMode mode) throws Exception {
        Path profile = directory.resolve("profile");
        RunMode other = mode == RunMode.CAMPAIGN ? RunMode.INFINITE : RunMode.CAMPAIGN;
        RecordsService service = new RecordsService(profile);
        try {
            complete(service, track("old", mode, 1000));
            complete(service, track("other", other, 300));
            RunSession longRun = new RunSession("overflow", mode);
            longRun.startActiveSegment(0);
            longRun.sampleGhost(0, 10, 0);
            long end = TimeUnit.MILLISECONDS.toNanos(GhostTrack.MAX_SAMPLES * GhostTrack.INTERVAL_MILLIS);
            longRun.sampleGhost(end, 20, 2000);
            longRun.stopActiveSegment(end);
            RunRecord best = longRun.finish(2000, 1, 2);
            assertTrue(longRun.getGhostTrack().isEmpty());
            service.startRun(best.getRunId());
            assertTrue(service.completeRunWithComparison(best, longRun.getGhostTrack()).isPresent());
            assertEquals(2000, service.getHighestScore(mode).orElseThrow());
            assertTrue(service.getGhost(mode).isEmpty(), "Old ghost must not stand in for the higher unrecorded best");
            assertEquals("other", service.getGhost(other).orElseThrow().getRun().getRunId());
        } finally { service.close(); }

        GhostStore store = new GhostStore(profile);
        assertEquals("old", store.load(mode).orElseThrow().getRun().getRunId(), "Preserve the old file");
        RecordsService reopened = new RecordsService(profile);
        try {
            assertTrue(reopened.getGhost(mode).isEmpty(), "Restart must not resurrect the stale file");
            complete(reopened, track("between", mode, 1500));
            assertTrue(reopened.getGhost(mode).isEmpty(), "An intermediate score must not restore an outdated ghost");
            assertEquals(2000, reopened.getHighestScore(mode).orElseThrow());
            complete(reopened, track("new-best", mode, 2500));
            assertEquals("new-best", reopened.getGhost(mode).orElseThrow().getRun().getRunId());
            assertEquals("other", reopened.getGhost(other).orElseThrow().getRun().getRunId());
        } finally { reopened.close(); }
        RecordsService finalReload = new RecordsService(profile);
        try {
            assertEquals("new-best", finalReload.getGhost(mode).orElseThrow().getRun().getRunId());
        } finally { finalReload.close(); }
    }

    @ParameterizedTest
    @EnumSource(value = RunMode.class, names = { "CAMPAIGN", "INFINITE" })
    void failedGhostWriteAfterProfileSaveDoesNotResurrectOldGhost(final RunMode mode) throws Exception {
        Path profile = directory.resolve("profile");
        RecordsService initial = new RecordsService(profile);
        try { complete(initial, track("old", mode, 1000)); }
        finally { initial.close(); }
        Path ghostFile = new GhostStore(profile).path(mode);
        byte[] originalGhost = Files.readAllBytes(ghostFile);
        // A nonempty backup directory makes the replacement fail on Windows and POSIX.
        Path backupBlocker = Path.of(ghostFile + ".bak");
        Files.createDirectory(backupBlocker);
        Files.writeString(backupBlocker.resolve("keep"), "preserve");

        RecordsService service = new RecordsService(profile);
        try {
            complete(service, track("new-best", mode, 2000));
            assertEquals("new-best", service.getGhost(mode).orElseThrow().getRun().getRunId(),
                    "The matching in-memory recording is usable for the current session");
        } finally { service.close(); }
        assertNotNull(service.getGhostWarning());
        assertArrayEquals(originalGhost, Files.readAllBytes(ghostFile));
        assertEquals("preserve", Files.readString(backupBlocker.resolve("keep")));
        assertTrue(new ProfileStore(profile).load().getRecords().stream()
                .anyMatch(run -> run.getRunId().equals("new-best") && run.getScore() == 2000),
                "The profile must contain the new best even though ghost storage failed");

        RecordsService reopened = new RecordsService(profile);
        try {
            assertEquals(2000, reopened.getHighestScore(mode).orElseThrow());
            assertTrue(reopened.getGhost(mode).isEmpty(), "The old on-disk ghost must be disabled after restart");
            complete(reopened, track("between", mode, 1500));
            assertTrue(reopened.getGhost(mode).isEmpty());
        } finally { reopened.close(); }
        RecordsService secondReload = new RecordsService(profile);
        try {
            assertEquals(2000, secondReload.getHighestScore(mode).orElseThrow());
            assertTrue(secondReload.getGhost(mode).isEmpty());
        } finally { secondReload.close(); }
        assertArrayEquals(originalGhost, Files.readAllBytes(ghostFile));
    }

    private static void complete(final RecordsService service, final GhostTrack track) {
        service.startRun(track.getRun().getRunId());
        assertTrue(service.completeRunWithComparison(track.getRun(), Optional.of(track)).isPresent());
    }

    private static GhostTrack track(final String id, final RunMode mode, final int score) {
        RunRecord run = new RunRecord(id, score, 1, 100, 1, mode);
        return new GhostTrack(run, java.util.List.of(new GhostTrack.Sample(0, 10, 0),
                new GhostTrack.Sample(100, 20, score)));
    }
}
