package records;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Independent versioned files; failure never changes the records profile. */
public final class GhostStore {
    private static final int MAGIC = 0x47485331;
    private final Path profile;

    public GhostStore(final Path profile) { this.profile = profile.toAbsolutePath(); }

    public Path path(final RunMode mode) {
        if (mode == null || mode == RunMode.UNKNOWN)
            throw new IllegalArgumentException("A playable mode is required.");
        return this.profile.resolveSibling(this.profile.getFileName() + ".ghost-" + mode.name() + ".bin");
    }

    public Optional<GhostTrack> load(final RunMode mode) throws IOException {
        Path file = path(mode);
        return Files.exists(file) ? Optional.of(read(file, mode)) : Optional.empty();
    }

    public void write(final GhostTrack track) throws IOException {
        RunRecord run = track.getRun();
        Path target = path(run.getMode());
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), "ghost-", ".tmp");
        try {
            try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(temp))) {
                out.writeInt(MAGIC);
                out.writeUTF(run.getMode().name());
                out.writeUTF(run.getRunId());
                out.writeInt(run.getScore());
                out.writeInt(run.getEnemiesDefeated());
                out.writeLong(run.getActiveDurationMillis());
                out.writeLong(run.getCompletionTimeMillis());
                out.writeInt(track.getSamples().size());
                for (GhostTrack.Sample sample : track.getSamples()) {
                    out.writeLong(sample.activeMillis());
                    out.writeInt(sample.x());
                    out.writeInt(sample.score());
                }
            }
            read(temp, run.getMode());
            if (Files.exists(target)) {
                // Preserve a prior valid recording, or quarantine corrupt input.
                boolean valid;
                try { read(target, run.getMode()); valid = true; }
                catch (IOException exception) { valid = false; }
                if (valid) {
                    Path backupTemp = Files.createTempFile(target.getParent(), "ghost-backup-", ".tmp");
                    try {
                        Files.copy(target, backupTemp, StandardCopyOption.REPLACE_EXISTING);
                        read(backupTemp, run.getMode());
                        replace(backupTemp, target.resolveSibling(target.getFileName() + ".bak"));
                    } finally { Files.deleteIfExists(backupTemp); }
                } else {
                    Files.copy(target, target.resolveSibling(target.getFileName() + ".corrupt-" + UUID.randomUUID()));
                }
            }
            replace(temp, target);
        } finally { Files.deleteIfExists(temp); }
    }

    private static void replace(final Path source, final Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static GhostTrack read(final Path file, final RunMode mode) throws IOException {
        // Reject unbounded input before allocating sample storage.
        if (Files.size(file) > 16L * GhostTrack.MAX_SAMPLES + 70000)
            throw new IOException("Ghost file is too large.");
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            if (in.readInt() != MAGIC || !mode.name().equals(in.readUTF()))
                throw new IOException("Invalid ghost version or mode.");
            RunRecord run = new RunRecord(in.readUTF(), in.readInt(), in.readInt(),
                    in.readLong(), in.readLong(), mode);
            int count = in.readInt();
            if (count < 1 || count > GhostTrack.MAX_SAMPLES)
                throw new IOException("Invalid ghost sample count.");
            List<GhostTrack.Sample> samples = new ArrayList<>();
            for (int i = 0; i < count; i++)
                samples.add(new GhostTrack.Sample(in.readLong(), in.readInt(), in.readInt()));
            if (in.read() != -1) throw new IOException("Unexpected ghost trailing data.");
            return new GhostTrack(run, samples);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Invalid ghost data.", exception);
        }
    }
}
