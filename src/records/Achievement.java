package records;

/** A fixed achievement in the single local player profile. */
public enum Achievement {
    FIRST_RUN("first_run", "First Flight", "Complete your first run."),
    FIRST_ENEMY("first_enemy", "First Contact", "Defeat your first enemy."),
    TWENTY_ENEMIES("twenty_enemies", "Ace Pilot", "Defeat 20 enemies in one run."),
    SIXTY_SECONDS("sixty_seconds", "Still Flying", "Survive 60 active seconds in one run."),
    SURVIVAL_CHALLENGE("survival_challenge", "Survival Champion", "Clear the 60-Second Survival challenge."),
    BEAT_HIGH_SCORE("beat_high_score", "Top That", "Beat a previous run's high score."),
    ALL_ACHIEVEMENTS("all_achievements", "Completionist", "Earn original five + Survival Champion."),
    SURVIVAL_PACIFIST("survival_pacifist", "Cosmic Pacifist", "Clear 60-Second Survival without firing.");

    private final String id;
    private final String name;
    private final String condition;

    Achievement(final String id, final String name, final String condition) {
        this.id = id;
        this.name = name;
        this.condition = condition;
    }

    public String getId() { return this.id; }
    public String getName() { return this.name; }
    public String getCondition() { return this.condition; }

    /** Hidden titles stay off the list until unlocked and never count toward Completionist. */
    public boolean isHidden() { return this == SURVIVAL_PACIFIST; }

    public static Achievement fromId(final String id) {
        for (Achievement value : values())
            if (value.id.equals(id))
                return value;
        return null;
    }
}
