package records;

/** Legacy records have no reliable mode and are never guessed into one. */
public enum RunMode {
    UNKNOWN, CAMPAIGN, INFINITE;

    GhostTrack.Mode ghostMode() {
        return switch (this) {
            case CAMPAIGN -> GhostTrack.Mode.CAMPAIGN;
            case INFINITE -> GhostTrack.Mode.INFINITE;
            case UNKNOWN -> throw new IllegalArgumentException("Unknown runs have no ghost mode.");
        };
    }
}
