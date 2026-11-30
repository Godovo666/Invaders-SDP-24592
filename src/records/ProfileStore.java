package records;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/** Versioned UTF-8 profile storage with validation, backup, and atomic replace. */
public final class ProfileStore {
    /**
     * Version 2 keeps achievement IDs this build does not know (written by a
     * newer build) and reserves per-stage results on each run for 3.10. Version 1
     * profiles load unchanged, with no stage data, and are saved as version 2.
     */
    private static final String VERSION = "2";
    private static final String VERSION_1 = "1";
    private static final int MAX_ACHIEVEMENTS = 1000;
    private static final int MAX_STAGES_PER_RUN = 1000;
    private final Path file;
    private final Path backup;
    private String loadWarning;

    public ProfileStore(final Path file) {
        this.file = file;
        this.backup = file.resolveSibling(file.getFileName().toString() + ".bak");
    }

    public ProfileSnapshot load() throws IOException {
        if (!Files.exists(this.file) && !Files.exists(this.backup))
            return new ProfileSnapshot(new ArrayList<RunRecord>(),
                    new LinkedHashMap<String, Long>());
        IOException primaryError = null;
        if (Files.exists(this.file)) {
            try {
                return read(this.file);
            } catch (IOException exception) {
                primaryError = exception;
                Path quarantine = quarantinePath();
                try {
                    Files.copy(this.file, quarantine);
                } catch (IOException copyError) {
                    exception.addSuppressed(copyError);
                }
            }
        }
        if (Files.exists(this.backup)) {
            try {
                ProfileSnapshot recovered = read(this.backup);
                write(recovered);
                this.loadWarning = "Profile was restored from backup; newer progress may be unavailable.";
                return recovered;
            } catch (IOException backupError) {
                if (primaryError != null)
                    backupError.addSuppressed(primaryError);
                throw backupError;
            }
        }
        throw primaryError == null ? new IOException("Profile is unavailable.")
                : primaryError;
    }

    public String getLoadWarning() { return this.loadWarning; }

    public synchronized void write(final ProfileSnapshot snapshot)
            throws IOException {
        Path parent = this.file.toAbsolutePath().getParent();
        Files.createDirectories(parent);
        Properties properties = new Properties();
        properties.setProperty("version", VERSION);
        properties.setProperty("record.count",
                Integer.toString(snapshot.getRecords().size()));
        int index = 0;
        for (RunRecord record : snapshot.getRecords()) {
            String prefix = "record." + index++ + ".";
            properties.setProperty(prefix + "id", record.getRunId());
            properties.setProperty(prefix + "score", Integer.toString(record.getScore()));
            properties.setProperty(prefix + "enemies", Integer.toString(record.getEnemiesDefeated()));
            properties.setProperty(prefix + "duration", Long.toString(record.getActiveDurationMillis()));
            properties.setProperty(prefix + "completed", Long.toString(record.getCompletionTimeMillis()));
            properties.setProperty(prefix + "stage.count", Integer.toString(record.getStages().size()));
            int stageIndex = 0;
            for (StageResult stage : record.getStages()) {
                String stagePrefix = prefix + "stage." + stageIndex++ + ".";
                properties.setProperty(stagePrefix + "level", Integer.toString(stage.getLevel()));
                properties.setProperty(stagePrefix + "active", Long.toString(stage.getActiveMillis()));
                properties.setProperty(stagePrefix + "shots", Integer.toString(stage.getShotsFired()));
                properties.setProperty(stagePrefix + "hits", Integer.toString(stage.getShotsHit()));
                properties.setProperty(stagePrefix + "enemies", Integer.toString(stage.getEnemiesDefeated()));
            }
        }
        properties.setProperty("achievement.count",
                Integer.toString(snapshot.getUnlockTimes().size()));
        index = 0;
        for (Map.Entry<String, Long> entry : snapshot.getUnlockTimes().entrySet()) {
            String prefix = "achievement." + index++ + ".";
            properties.setProperty(prefix + "id", entry.getKey());
            properties.setProperty(prefix + "unlocked", Long.toString(entry.getValue()));
        }

        Path temporary = Files.createTempFile(parent, "profile-", ".tmp");
        boolean moved = false;
        try {
            try (BufferedWriter writer = Files.newBufferedWriter(temporary,
                    StandardCharsets.UTF_8)) {
                properties.store(writer, "Space Invaders local profile");
            }
            read(temporary);
            if (Files.exists(this.file)) {
                boolean validCurrent = true;
                try {
                    read(this.file);
                } catch (IOException invalidCurrent) {
                    validCurrent = false;
                }
                if (validCurrent) {
                    // A backup write failure must abort, rather than being
                    // mistaken for corruption and silently discarding protection.
                    Path backupTemporary = Files.createTempFile(parent, "backup-", ".tmp");
                    try {
                        Files.copy(this.file, backupTemporary,
                                StandardCopyOption.REPLACE_EXISTING);
                        read(backupTemporary);
                        replaceFile(backupTemporary, this.backup);
                    } finally {
                        Files.deleteIfExists(backupTemporary);
                    }
                } else {
                    Files.copy(this.file, quarantinePath());
                }
            }
            replaceFile(temporary, this.file);
            moved = true;
        } finally {
            if (!moved)
                Files.deleteIfExists(temporary);
        }
    }

    private static void replaceFile(final Path source, final Path target)
            throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static ProfileSnapshot read(final Path path) throws IOException {
        Properties properties = new Properties();
        try (BufferedReader reader = Files.newBufferedReader(path,
                StandardCharsets.UTF_8)) {
            properties.load(reader);
        } catch (IllegalArgumentException exception) {
            throw new IOException("Profile contains invalid properties.", exception);
        }
        String version = properties.getProperty("version");
        if (!VERSION.equals(version) && !VERSION_1.equals(version))
            throw new IOException("Unsupported profile version.");
        boolean hasStages = VERSION.equals(version);
        int recordCount = count(properties, "record.count", 100000);
        List<RunRecord> records = new ArrayList<RunRecord>();
        Map<String, Boolean> ids = new LinkedHashMap<String, Boolean>();
        for (int i = 0; i < recordCount; i++) {
            String prefix = "record." + i + ".";
            String id = required(properties, prefix + "id");
            if (ids.put(id, Boolean.TRUE) != null)
                throw new IOException("Duplicate run ID in profile.");
            try {
                records.add(new RunRecord(id,
                        Integer.parseInt(required(properties, prefix + "score")),
                        Integer.parseInt(required(properties, prefix + "enemies")),
                        Long.parseLong(required(properties, prefix + "duration")),
                        Long.parseLong(required(properties, prefix + "completed")),
                        hasStages ? readStages(properties, prefix)
                                : new ArrayList<StageResult>()));
            } catch (IllegalArgumentException exception) {
                throw new IOException("Invalid run record in profile.", exception);
            }
        }
        // Unknown IDs come from a newer build: keep them instead of
        // treating the whole profile as corrupt.
        int achievementCount = count(properties, "achievement.count",
                MAX_ACHIEVEMENTS);
        Map<String, Long> unlocked = new LinkedHashMap<String, Long>();
        for (int i = 0; i < achievementCount; i++) {
            String prefix = "achievement." + i + ".";
            String id = required(properties, prefix + "id");
            if (unlocked.containsKey(id))
                throw new IOException("Duplicate achievement ID.");
            long time;
            try {
                time = Long.parseLong(required(properties, prefix + "unlocked"));
            } catch (NumberFormatException exception) {
                throw new IOException("Invalid achievement time.", exception);
            }
            if (time <= 0)
                throw new IOException("Invalid achievement time.");
            unlocked.put(id, Long.valueOf(time));
        }
        return new ProfileSnapshot(records, unlocked);
    }

    private static List<StageResult> readStages(final Properties properties,
            final String recordPrefix) throws IOException {
        int stageCount = count(properties, recordPrefix + "stage.count",
                MAX_STAGES_PER_RUN);
        List<StageResult> stages = new ArrayList<StageResult>();
        for (int i = 0; i < stageCount; i++) {
            String prefix = recordPrefix + "stage." + i + ".";
            stages.add(new StageResult(
                    Integer.parseInt(required(properties, prefix + "level")),
                    Long.parseLong(required(properties, prefix + "active")),
                    Integer.parseInt(required(properties, prefix + "shots")),
                    Integer.parseInt(required(properties, prefix + "hits")),
                    Integer.parseInt(required(properties, prefix + "enemies"))));
        }
        return stages;
    }

    private static int count(final Properties properties, final String key,
            final int maximum) throws IOException {
        try {
            int value = Integer.parseInt(required(properties, key));
            if (value < 0 || value > maximum)
                throw new IOException("Invalid count for " + key);
            return value;
        } catch (NumberFormatException exception) {
            throw new IOException("Invalid count for " + key, exception);
        }
    }

    private static String required(final Properties properties, final String key)
            throws IOException {
        String value = properties.getProperty(key);
        if (value == null || value.trim().length() == 0)
            throw new IOException("Missing profile field: " + key);
        return value;
    }

    private Path quarantinePath() {
        return this.file.resolveSibling(this.file.getFileName() + ".corrupt-"
                + UUID.randomUUID().toString());
    }
}
