package audio;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedInputStream;
import java.io.InputStream;
import java.util.Optional;
import java.util.OptionalInt;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

import org.junit.jupiter.api.Test;

import records.PersonalBestComparison;

/** Celebration rule and track asset of the team theme (KAN-38). */
class TeamThemeTest {

    @Test
    void celebratesOnlyAStrictlyHigherPersonalBest() {
        assertTrue(TeamTheme.celebratesNewBest(
                Optional.of(new PersonalBestComparison(1200, OptionalInt.of(1000)))));
        assertFalse(TeamTheme.celebratesNewBest(
                Optional.of(new PersonalBestComparison(1000, OptionalInt.of(1000)))), "tie");
        assertFalse(TeamTheme.celebratesNewBest(
                Optional.of(new PersonalBestComparison(800, OptionalInt.of(1000)))), "lower");
        assertFalse(TeamTheme.celebratesNewBest(
                Optional.of(new PersonalBestComparison(500, OptionalInt.empty()))), "first run");
        assertFalse(TeamTheme.celebratesNewBest(Optional.empty()), "no comparison");
        assertFalse(TeamTheme.celebratesNewBest(null), "null");
    }

    @Test
    void themeTrackIsAPlayablePcmWav() throws Exception {
        InputStream raw = TeamTheme.class.getClassLoader().getResourceAsStream(TeamTheme.PATH);
        assertNotNull(raw, "team theme missing from the classpath");
        try (AudioInputStream stream = AudioSystem.getAudioInputStream(
                new BufferedInputStream(raw))) {
            AudioFormat format = stream.getFormat();
            assertTrue(format.getEncoding() == AudioFormat.Encoding.PCM_SIGNED
                    && format.getSampleSizeInBits() == 16, "expected 16-bit PCM: " + format);
            assertTrue(AudioSystem.isConversionSupported(AudioMixer.FORMAT, format),
                    "mixer cannot convert " + format);
            double seconds = stream.getFrameLength() / format.getFrameRate();
            assertTrue(seconds > 20, "track unexpectedly short: " + seconds);
        }
    }
}
