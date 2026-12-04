package audio;

import java.util.Optional;

import records.PersonalBestComparison;

/**
 * The "Chinese can fly" team theme (Jira KAN-38): 中国人能飞 (Chinese Can Fly),
 * credited in {@code res/audio/bgm/CREDITS.md}.
 *
 * <p>The theme plays on the Records screen and on the results screen when a
 * completed run beats the previous personal best.
 */
public final class TeamTheme {

    /** Classpath path of the theme track. */
    public static final String PATH = "audio/bgm/music_chinese_can_fly.wav";

    /** Text shown on the Records screen while the theme plays. */
    public static final String NOW_PLAYING = "BGM: Chinese Can Fly";

    /** Approximate tempo of the track, used only to animate the now-playing line. */
    public static final int APPROXIMATE_BPM = 106;

    private TeamTheme() {
    }

    /**
     * Whether a results screen should celebrate with the theme: only when the
     * run strictly beats an earlier personal best (not a first run or a tie).
     */
    public static boolean celebratesNewBest(final Optional<PersonalBestComparison> comparison) {
        return comparison != null && comparison.isPresent()
                && comparison.get().differenceFromPreviousBest().orElse(0L) > 0;
    }

    /** Starts the theme as looping background music. */
    public static void play() {
        AudioManager.playBGM(PATH);
    }
}
