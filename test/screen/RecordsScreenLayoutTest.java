package screen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Canvas;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.swing.DebugGraphics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import engine.Core;
import engine.DrawManager;
import records.Achievement;
import records.RecordsService;
import records.RunRecord;

/**
 * KAN-15 (3.7): the Records screen shows personal bests, rankings and
 * achievements in readable layouts, and Esc/Space return to the menu.
 */
class RecordsScreenLayoutTest {
    /** Supported window sizes (smallest and default). */
    private static final int[][] WINDOWS = { { 432, 490 }, { 448, 520 } };

    @TempDir
    Path directory;

    /** One drawn line of text and its bounding box. */
    private static final class Text {
        final String value;
        final int left;
        final int right;
        final int top;
        final int bottom;

        Text(final String value, final int x, final int y, final FontMetrics metrics) {
            this.value = value;
            this.left = x;
            this.right = x + metrics.stringWidth(value);
            this.top = y - metrics.getAscent();
            this.bottom = y + metrics.getDescent();
        }

        @Override
        public String toString() {
            return "\"" + value + "\" [" + left + ".." + right + " x " + top + ".." + bottom + "]";
        }
    }

    /** Records every string the screen draws, then draws it as usual. */
    private static final class RecordingGraphics extends DebugGraphics {
        private final List<Text> texts;

        RecordingGraphics(final Graphics graphics, final List<Text> texts) {
            super(graphics);
            this.texts = texts;
        }

        @Override
        public void drawString(final String value, final int x, final int y) {
            this.texts.add(new Text(value, x, y, getFontMetrics()));
            super.drawString(value, x, y);
        }
    }

    private static List<Text> render(final int width, final int height,
            final RecordsService service, final int tab, final int page) throws Exception {
        DrawManager draw = Core.getDrawManager();
        Screen screen = new Screen(width, height, 60);
        Field graphics = DrawManager.class.getDeclaredField("backBufferGraphics");
        graphics.setAccessible(true);
        List<Text> texts = new ArrayList<Text>();
        draw.initDrawing(screen);
        Graphics original = (Graphics) graphics.get(null);
        graphics.set(null, new RecordingGraphics(original, texts));
        try {
            draw.drawRecordsPage(screen, service, tab, page);
        } finally {
            graphics.set(null, original);
        }
        return texts;
    }

    /** Every line stays inside the window and no two lines overlap. */
    private static void assertReadable(final List<Text> texts, final int width,
            final int height, final String what) {
        assertFalse(texts.isEmpty(), what + " draws text");
        for (Text text : texts) {
            assertTrue(text.left >= 0 && text.right <= width && text.top >= 0
                    && text.bottom <= height, what + ": outside " + width + "x" + height + ": " + text);
        }
        for (int i = 0; i < texts.size(); i++)
            for (int j = i + 1; j < texts.size(); j++) {
                Text a = texts.get(i);
                Text b = texts.get(j);
                boolean overlap = a.left < b.right && b.left < a.right
                        && a.top < b.bottom && b.top < a.bottom;
                assertFalse(overlap, what + ": " + a + " overlaps " + b);
            }
    }

    private static long count(final List<Text> texts, final String value) {
        return texts.stream().filter(text -> text.value.equals(value)).count();
    }

    /**
     * Every listed achievement appears across the pages with its state and
     * condition, unlocked ones with their unlock time, and Completionist with
     * its progress. Locked hidden titles do not reveal their name.
     */
    private static void assertAchievementEntries(final RecordsService service,
            final int width, final int height) throws Exception {
        List<Text> all = new ArrayList<Text>();
        for (int page = 0; page < DrawManager.getAchievementPageCount(); page++)
            all.addAll(render(width, height, service, 1, page));
        int unlockedCount = 0;
        for (Achievement achievement : Achievement.values()) {
            Long unlocked = service.getUnlockTime(achievement);
            if (achievement.isHidden() && unlocked == null) {
                assertEquals(0, all.stream()
                        .filter(text -> text.value.startsWith(achievement.getName())).count(),
                        achievement + " stays hidden until unlocked");
                continue;
            }
            String state = unlocked == null ? " [Locked]"
                    : achievement.isHidden() ? " [Hidden title]" : " [Unlocked]";
            assertEquals(1, count(all, achievement.getName() + state),
                    width + "x" + height + ": entry for " + achievement + " in " + all);
            assertTrue(count(all, achievement.getCondition()) >= 1,
                    width + "x" + height + ": condition for " + achievement);
            if (unlocked != null)
                unlockedCount++;
        }
        assertEquals(unlockedCount, all.stream()
                .filter(text -> text.value.startsWith("Unlocked: ")).count(),
                "one unlock time per unlocked achievement");
        assertEquals(1, count(all, "Progress: " + service.getCompletionistProgress()
                + "/" + RecordsService.getCompletionistTarget()), "Completionist progress");
    }

    private RecordsService service(final String name) {
        return new RecordsService(this.directory.resolve(name + ".properties"));
    }

    @Test
    void emptyProfileShowsEmptyStatesInBothWindows() throws Exception {
        RecordsService service = service("empty");
        try {
            for (int[] window : WINDOWS) {
                List<Text> records = render(window[0], window[1], service, 0, 0);
                assertReadable(records, window[0], window[1], "empty records tab");
                assertEquals(2, count(records, "No completed runs yet."),
                        "personal bests and ranking both show the empty state");
                assertEquals(1, count(records, "Profile ready"));
                for (int page = 0; page < DrawManager.getAchievementPageCount(); page++)
                    assertReadable(render(window[0], window[1], service, 1, page),
                            window[0], window[1], "empty achievements page " + (page + 1));
                assertAchievementEntries(service, window[0], window[1]);
            }
        } finally {
            service.close();
        }
    }

    @Test
    void fullRankingShowsTheTopTenInBothWindows() throws Exception {
        RecordsService service = service("full");
        try {
            // Eleven runs with wide values; the lowest score must be left out.
            for (int i = 0; i < 11; i++) {
                String id = "run-" + i;
                service.startRun(id);
                service.completeRun(new RunRecord(id, 9999000 + i, 999, 3599900L,
                        1795000000000L + i));
            }
            for (int[] window : WINDOWS) {
                List<Text> records = render(window[0], window[1], service, 0, 0);
                assertReadable(records, window[0], window[1], "ten-run ranking");
                List<String> rows = new ArrayList<String>();
                for (Text text : records)
                    if (text.value.matches("^\\s?\\d+\\. .*"))
                        rows.add(text.value);
                assertEquals(10, rows.size(), "exactly ten ranking rows: " + rows);
                assertTrue(rows.get(0).startsWith(" 1. 9999010 pts"), rows.get(0));
                assertTrue(rows.get(9).startsWith("10. 9999001 pts"), rows.get(9));
                assertFalse(rows.toString().contains("9999000 pts"), "the eleventh run is not shown");
                assertEquals(1, count(records, "Highest score: 9999010"));
            }
        } finally {
            service.close();
        }
    }

    @Test
    void unlockedAchievementPagesFitBothWindows() throws Exception {
        RecordsService service = service("unlocked");
        try {
            service.startRun("first");
            for (int i = 0; i < 20; i++)
                service.enemyDefeated("first", "enemy-" + i);
            service.activeDuration("first", 60000L);
            service.completeRun(new RunRecord("first", 100, 20, 60000L, 1795000000000L));
            service.startRun("second");
            service.completeRun(new RunRecord("second", 200, 0, 1000L, 1795000001000L));
            // Zero shots also unlocks the hidden Cosmic Pacifist title from #19.
            service.completeSurvivalChallengeWithUnlocks(0);
            assertTrue(service.getUnlockTime(Achievement.ALL_ACHIEVEMENTS) != null,
                    "every 3.5 achievement, Survival Champion and Completionist are unlocked");
            assertTrue(service.getUnlockTime(Achievement.SURVIVAL_PACIFIST) != null,
                    "the hidden title is unlocked too");
            for (int[] window : WINDOWS) {
                for (int page = 0; page < DrawManager.getAchievementPageCount(); page++)
                    assertReadable(render(window[0], window[1], service, 1, page),
                            window[0], window[1], "unlocked achievements page " + (page + 1));
                assertAchievementEntries(service, window[0], window[1]);
            }
        } finally {
            service.close();
        }
    }

    @Test
    void escapeAndSpaceReturnToTheMenuOverRepeatedVisits() throws Exception {
        RecordsService service = service("visits");
        try {
            service.startRun("run");
            service.completeRun(new RunRecord("run", 300, 3, 5000L, 1795000000000L));
            Map<String, Long> unlockedBefore = unlockTimes(service);
            int[] keys = { KeyEvent.VK_ESCAPE, KeyEvent.VK_SPACE };
            for (int visit = 0; visit < 10; visit++) {
                PlayerRecordsScreen screen = new PlayerRecordsScreen(432, 490, 60, service);
                screen.inputDelay = Core.getCooldown(0);
                screen.isRunning = true;
                if (visit % 3 == 1)
                    press(screen, KeyEvent.VK_RIGHT);
                press(screen, keys[visit % 2]);
                assertFalse(screen.isRunning, "visit " + visit + " closes the page");
                assertEquals(1, screen.returnCode, "visit " + visit + " returns to the main menu");
            }
            assertEquals(1, service.getRecordCount(), "browsing does not change records");
            assertEquals(unlockedBefore, unlockTimes(service), "browsing does not change achievements");
        } finally {
            service.close();
        }
    }

    @Test
    void theKeyThatOpenedThePageDoesNotCloseItImmediately() throws Exception {
        RecordsService service = service("held");
        try {
            for (int key : new int[] { KeyEvent.VK_SPACE, KeyEvent.VK_ESCAPE }) {
                PlayerRecordsScreen screen = new PlayerRecordsScreen(432, 490, 60, service);
                screen.isRunning = true;
                press(screen, key);
                assertTrue(screen.isRunning,
                        "a key still held from the menu is ignored during the input delay");
            }
        } finally {
            service.close();
        }
    }

    private static Map<String, Long> unlockTimes(final RecordsService service) {
        Map<String, Long> times = new java.util.LinkedHashMap<String, Long>();
        for (Achievement achievement : Achievement.values())
            times.put(achievement.getId(), service.getUnlockTime(achievement));
        return times;
    }

    private static void press(final PlayerRecordsScreen screen, final int key) throws Exception {
        Field field = PlayerRecordsScreen.class.getDeclaredField("nextInputAt");
        field.setAccessible(true);
        field.setLong(screen, 0);
        Canvas source = new Canvas();
        screen.inputManager.keyPressed(new KeyEvent(source, KeyEvent.KEY_PRESSED,
                0, 0, key, KeyEvent.CHAR_UNDEFINED));
        try {
            screen.update();
        } finally {
            screen.inputManager.keyReleased(new KeyEvent(source, KeyEvent.KEY_RELEASED,
                    0, 0, key, KeyEvent.CHAR_UNDEFINED));
        }
    }
}
