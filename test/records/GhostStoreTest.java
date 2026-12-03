package records;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Requirement 3.8 ghost storage (Jira KAN-27). All files live in a temporary directory. */
class GhostStoreTest {

    @TempDir
    Path directory;

    private final List<String> warnings = new ArrayList<String>();
    private final Handler capture = new Handler() {
        @Override public void publish(final LogRecord record) { warnings.add(record.getMessage()); }
        @Override public void flush() { }
        @Override public void close() { }
    };
    private final Logger logger = Logger.getLogger(GhostStore.class.getName());

    @BeforeEach
    void captureLogs() { this.logger.addHandler(this.capture); }

    @AfterEach
    void releaseLogs() { this.logger.removeHandler(this.capture); }

    @Test
    void eachModeRoundTripsInItsOwnFileWithoutTouchingTheProfile() throws Exception {
        Path profile = this.directory.resolve("profile.properties");
        new ProfileStore(profile).write(new ProfileSnapshot(
                Arrays.asList(new RunRecord("r", 5, 0, 0L, 1L)), new LinkedHashMap<String, Long>()));
        byte[] profileBytes = Files.readAllBytes(profile);

        GhostStore store = new GhostStore(this.directory);
        GhostTrack campaign = track(GhostTrack.Mode.CAMPAIGN, "camp", 3000);
        GhostTrack infinite = track(GhostTrack.Mode.INFINITE, "inf", 50);
        store.saveAsync(campaign).get(10, TimeUnit.SECONDS);
        store.saveAsync(infinite).get(10, TimeUnit.SECONDS);
        store.close();

        assertFalse(store.fileFor(GhostTrack.Mode.CAMPAIGN).equals(store.fileFor(GhostTrack.Mode.INFINITE)));
        assertEquals(Optional.of(campaign), new GhostStore(this.directory).load(GhostTrack.Mode.CAMPAIGN));
        assertEquals(Optional.of(infinite), new GhostStore(this.directory).load(GhostTrack.Mode.INFINITE));
        assertArrayEquals(profileBytes, Files.readAllBytes(profile), "records profile is separate");
        assertTrue(temporaryFiles().isEmpty());
    }

    @Test
    void saveAsyncReturnsBeforeTheWriteFinishes() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        GhostStore store = new GhostStore(this.directory, (source, target) -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
            }
            Files.move(source, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        });
        CompletableFuture<Void> pending = store.saveAsync(track(GhostTrack.Mode.CAMPAIGN, "slow", 1));
        assertFalse(pending.isDone(), "the game thread is not blocked by disk I/O");
        release.countDown();
        pending.get(10, TimeUnit.SECONDS);
        store.close();
        assertTrue(store.load(GhostTrack.Mode.CAMPAIGN).isPresent());
    }

    @Test
    void missingFileDisablesGhostQuietly() {
        assertEquals(Optional.empty(), new GhostStore(this.directory).load(GhostTrack.Mode.INFINITE));
        assertTrue(this.warnings.isEmpty(), "a first run without a ghost is normal");
    }

    @Test
    void corruptFileDisablesGhostLogsAndIsKept() throws IOException {
        GhostStore store = new GhostStore(this.directory);
        Path file = store.fileFor(GhostTrack.Mode.CAMPAIGN);
        byte[] corrupt = "version=1\nmode=campaign\nsample.count=3\nsample.0=1".getBytes(StandardCharsets.UTF_8);
        Files.write(file, corrupt);

        assertEquals(Optional.empty(), store.load(GhostTrack.Mode.CAMPAIGN));
        assertEquals(1, this.warnings.size());
        assertTrue(this.warnings.get(0).startsWith("Ghost disabled"), this.warnings.get(0));
        assertArrayEquals(corrupt, Files.readAllBytes(file), "unreadable ghost is left for inspection");

        RecordsService records = new RecordsService(this.directory.resolve("profile.properties"));
        assertFalse(records.isWritesBlocked(), "records profile is unaffected by a bad ghost");
        records.close();
    }

    @Test
    void wrongVersionOrModeDisablesGhost() throws Exception {
        GhostStore store = new GhostStore(this.directory);
        store.save(track(GhostTrack.Mode.CAMPAIGN, "c", 10));
        Path campaign = store.fileFor(GhostTrack.Mode.CAMPAIGN);
        String text = new String(Files.readAllBytes(campaign), StandardCharsets.UTF_8);

        Files.write(store.fileFor(GhostTrack.Mode.INFINITE), text.getBytes(StandardCharsets.UTF_8));
        assertEquals(Optional.empty(), store.load(GhostTrack.Mode.INFINITE), "mode mismatch");

        Files.write(campaign, text.replace("version=1", "version=9").getBytes(StandardCharsets.UTF_8));
        assertEquals(Optional.empty(), store.load(GhostTrack.Mode.CAMPAIGN), "future version");
        assertEquals(2, this.warnings.size());
    }

    @Test
    void failedWriteKeepsThePreviousGhost() throws Exception {
        GhostTrack previous = track(GhostTrack.Mode.INFINITE, "previous", 700);
        new GhostStore(this.directory).save(previous);

        GhostStore failing = new GhostStore(this.directory, (source, target) -> {
            throw new IOException("simulated rename failure");
        });
        GhostTrack better = track(GhostTrack.Mode.INFINITE, "better", 900);
        assertThrows(IOException.class, () -> failing.save(better));
        ExecutionException async = assertThrows(ExecutionException.class,
                () -> failing.saveAsync(better).get(10, TimeUnit.SECONDS));
        assertNotNull(async.getCause());
        failing.close();

        assertTrue(failing.getLastError().startsWith("Ghost save failed; previous ghost was kept"));
        assertEquals(Optional.of(previous), new GhostStore(this.directory).load(GhostTrack.Mode.INFINITE));
        assertTrue(temporaryFiles().isEmpty(), "failed writes clean up their temporary file");
    }

    @Test
    void oversizedFileIsRejectedBeforeItIsParsed() throws Exception {
        GhostStore store = new GhostStore(this.directory);
        store.save(track(GhostTrack.Mode.CAMPAIGN, "padded", 1));
        Path file = store.fileFor(GhostTrack.Mode.CAMPAIGN);
        assertTrue(store.load(GhostTrack.Mode.CAMPAIGN).isPresent(), "valid before padding");

        // Still a valid one-sample ghost, only padded with comment lines past the limit,
        // so the sample-count check alone would accept it.
        StringBuilder padded = new StringBuilder(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
        String comment = "#" + "x".repeat(1023) + "\n";
        while (padded.length() <= GhostStore.MAX_FILE_BYTES)
            padded.append(comment);
        Files.write(file, padded.toString().getBytes(StandardCharsets.UTF_8));
        long size = Files.size(file);

        assertEquals(Optional.empty(), store.load(GhostTrack.Mode.CAMPAIGN));
        assertEquals(1, this.warnings.size());
        assertTrue(this.warnings.get(0).contains("size limit"), this.warnings.get(0));
        assertEquals(size, Files.size(file), "oversized ghost is left for inspection");
    }

    @Test
    void largestPossibleTrackStaysUnderTheSizeLimit() throws Exception {
        int[] positions = new int[GhostTrack.MAX_SAMPLES];
        int[] scores = new int[GhostTrack.MAX_SAMPLES];
        Arrays.fill(positions, Integer.MAX_VALUE);
        Arrays.fill(scores, Integer.MIN_VALUE);
        GhostTrack largest = new GhostTrack(GhostTrack.Mode.INFINITE, "largest", Integer.MIN_VALUE,
                positions, scores);
        GhostStore store = new GhostStore(this.directory);
        store.save(largest);

        assertTrue(Files.size(store.fileFor(GhostTrack.Mode.INFINITE)) <= GhostStore.MAX_FILE_BYTES);
        assertEquals(Optional.of(largest), store.load(GhostTrack.Mode.INFINITE));
    }

    @Test
    void emptyTrackIsRejectedWhenBuiltAndWhenLoaded() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack(GhostTrack.Mode.CAMPAIGN,
                "empty", 0, new int[0], new int[0]));

        GhostStore store = new GhostStore(this.directory);
        store.save(track(GhostTrack.Mode.CAMPAIGN, "one", 1));
        Path file = store.fileFor(GhostTrack.Mode.CAMPAIGN);
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        byte[] empty = text.replace("sample.count=1", "sample.count=0").replaceAll("(?m)^sample\\.0=.*\\R", "")
                .getBytes(StandardCharsets.UTF_8);
        Files.write(file, empty);

        assertEquals(Optional.empty(), store.load(GhostTrack.Mode.CAMPAIGN), "no ghost to replay");
        assertEquals(1, this.warnings.size());
        assertArrayEquals(empty, Files.readAllBytes(file), "empty ghost file is left for inspection");
    }

    @Test
    void singleSampleTrackPlaysBackWithoutInvalidIndexes() {
        GhostTrack track = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "one", 70, new int[] { 42 }, new int[] { 0 });
        assertEquals(0L, track.getDurationMillis());
        assertEquals(0, track.sampleIndexAt(-50L));
        assertEquals(0, track.sampleIndexAt(10_000L));
        assertEquals(42, track.getPosition(track.sampleIndexAt(10_000L)));
        assertEquals(0, track.scoreAt(0L));
        assertEquals(70, track.scoreAt(1L));
    }

    @Test
    void saveAfterCloseReturnsAFailedFutureInsteadOfThrowing() throws Exception {
        GhostStore store = new GhostStore(this.directory);
        store.close();

        CompletableFuture<Void> late = store.saveAsync(track(GhostTrack.Mode.CAMPAIGN, "late", 3));
        ExecutionException failure = assertThrows(ExecutionException.class, () -> late.get(10, TimeUnit.SECONDS));
        assertTrue(failure.getCause() instanceof IllegalStateException, String.valueOf(failure.getCause()));
        assertTrue(store.getLastError().startsWith("Ghost save skipped"), store.getLastError());
        assertEquals(1, this.warnings.size());
        assertFalse(Files.exists(store.fileFor(GhostTrack.Mode.CAMPAIGN)), "nothing is written after close");
    }

    @Test
    void negativePositionIsRejectedWhenBuiltAndWhenLoaded() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack(GhostTrack.Mode.INFINITE,
                "negative", 10, new int[] { 5, -1 }, new int[] { 0, 10 }));

        GhostStore store = new GhostStore(this.directory);
        store.save(new GhostTrack(GhostTrack.Mode.INFINITE, "edge", 10, new int[] { 0, 7 }, new int[] { 0, 10 }));
        assertTrue(store.load(GhostTrack.Mode.INFINITE).isPresent(), "x = 0 is the left edge, not invalid");

        Path file = store.fileFor(GhostTrack.Mode.INFINITE);
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        byte[] negative = text.replace("sample.1=7,", "sample.1=-7,").getBytes(StandardCharsets.UTF_8);
        Files.write(file, negative);

        assertEquals(Optional.empty(), store.load(GhostTrack.Mode.INFINITE));
        assertEquals(1, this.warnings.size());
        assertTrue(this.warnings.get(0).contains("Negative ghost position"), this.warnings.get(0));
        assertArrayEquals(negative, Files.readAllBytes(file), "invalid ghost is left for inspection");
    }

    @Test
    void finalScoreMayExceedTheLastSample() throws Exception {
        GhostTrack track = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "late-points", 150,
                new int[] { 10, 20 }, new int[] { 0, 100 });
        GhostStore store = new GhostStore(this.directory);
        store.save(track);
        assertEquals(Optional.of(track), store.load(GhostTrack.Mode.CAMPAIGN));
        assertEquals(100, track.scoreAt(100L));
        assertEquals(150, track.scoreAt(101L), "points after the last sample count once the run ends");
    }

    @Test
    void trackTimelineFollowsActiveTime() {
        GhostTrack track = new GhostTrack(GhostTrack.Mode.CAMPAIGN, "t", 99,
                new int[] { 10, 20, 30 }, new int[] { 0, 5, 40 });
        assertEquals(200L, track.getDurationMillis());
        assertEquals(0, track.sampleIndexAt(99L));
        assertEquals(1, track.sampleIndexAt(100L));
        assertEquals(5, track.scoreAt(150L));
        assertFalse(track.isFinishedAt(200L));
        assertTrue(track.isFinishedAt(201L));
        assertEquals(99, track.scoreAt(5000L), "after its run ended the ghost compares with its final score");
        assertThrows(IllegalArgumentException.class, () -> new GhostTrack(GhostTrack.Mode.CAMPAIGN,
                "bad", 0, new int[2], new int[1]));
    }

    private static GhostTrack track(final GhostTrack.Mode mode, final String id, final int samples) {
        int[] positions = new int[samples];
        int[] scores = new int[samples];
        for (int i = 0; i < samples; i++) {
            positions[i] = 200 + (i % 50) * 3;
            scores[i] = i * 10;
        }
        return new GhostTrack(mode, id, samples * 10, positions, scores);
    }

    private List<Path> temporaryFiles() throws IOException {
        List<Path> result = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(this.directory, "*.tmp")) {
            for (Path path : stream)
                result.add(path);
        }
        return result;
    }
}
