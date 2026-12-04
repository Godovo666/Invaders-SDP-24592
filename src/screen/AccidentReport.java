package screen;

/** Flavor text for the hit that cost the player their last life. */
public enum AccidentReport {
    ENEMY_COLLISION("Both pilots disagreed on who had right of way."),
    ENEMY_PROJECTILE("The ship successfully intercepted an enemy bullet.");

    private final String message;

    AccidentReport(final String message) {
        this.message = message;
    }

    public String getMessage() { return this.message; }
}
