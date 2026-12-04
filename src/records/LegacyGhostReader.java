package records;

import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads recordings created by the binary preview of KAN-26. */
final class LegacyGhostReader {
    private static final int MAGIC = 0x47485331;

    private LegacyGhostReader() {}

    static GhostTrack read(final Path profile, final RunMode mode) throws IOException {
        Path file = profile.resolveSibling(profile.getFileName() + ".ghost-" + mode.name() + ".bin");
        // Two writeUTF fields can occupy up to 65,537 bytes each.
        if (Files.size(file) > 16L * GhostTrack.MAX_SAMPLES + 132_000)
            throw new IOException("Legacy ghost exceeds the shared storage limit.");
        try (var in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != MAGIC || !mode.name().equals(in.readUTF()))
                throw new IOException("Invalid legacy ghost version or mode.");
            RunRecord run = new RunRecord(in.readUTF(), in.readInt(), in.readInt(),
                    in.readLong(), in.readLong(), mode);
            int count = in.readInt();
            if (count < 1 || count > GhostTrack.MAX_SAMPLES)
                throw new IOException("Invalid legacy ghost sample count.");
            int[] positions = new int[count];
            int[] scores = new int[count];
            for (int i = 0; i < count; i++) {
                long time = in.readLong();
                positions[i] = in.readInt();
                scores[i] = in.readInt();
                if (time != i * GhostTrack.SAMPLE_INTERVAL_MILLIS
                        || time > run.getActiveDurationMillis() || positions[i] < 0)
                    throw new IOException("Invalid legacy ghost sample.");
            }
            if (in.read() != -1)
                throw new IOException("Unexpected legacy ghost trailing data.");
            return new GhostTrack(mode.ghostMode(), run.getRunId(), run.getScore(),
                    run.getActiveDurationMillis(), positions, scores);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid legacy ghost data.", exception);
        }
    }
}
