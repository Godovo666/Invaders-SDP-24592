package screen;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Field;
import java.nio.file.Path;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import engine.Core;
import engine.GameSettings;
import engine.GameState;
import event.BulletMissedEvent;
import event.GameplayEventPublisher;
import event.LevelCompletedEvent;
import event.PlayerHitEvent;
import event.ShotFiredEvent;
import records.Achievement;
import records.RecordsService;
import records.RunSession;

/** KAN-29 + KAN-25: GameScreen forwards the stage events to the style achievement rules. */
class StageEventWiringTest {
    @TempDir
    Path directory;

    private Field global;
    private Object previous;
    private RecordsService service;

    @BeforeEach
    void installService() throws Exception {
        this.global = Core.class.getDeclaredField("recordsService");
        this.global.setAccessible(true);
        this.previous = this.global.get(null);
        this.service = new RecordsService(this.directory.resolve("profile.properties"));
        this.global.set(null, this.service);
    }

    @AfterEach
    void restoreService() throws Exception {
        this.global.set(null, this.previous);
        this.service.close();
    }

    private GameplayEventPublisher stage(final String runId) {
        this.service.startRun(runId);
        GameScreen game = new GameScreen(new GameState(1, 0, 3, 0, 0),
                new GameSettings(1, 1, 60, 2000), false, 448, 520, 60,
                new RunSession(runId));
        game.initialize();
        return game.getGameplayEvents();
    }

    @Test
    void aCleanAccurateStageUnlocksAllThreeStageAchievements() {
        GameplayEventPublisher events = stage("clean");
        for (int i = 0; i < 20; i++)
            events.publish(new ShotFiredEvent("clean", "flight-" + i));
        events.publish(new BulletMissedEvent("clean", "flight-0"));
        events.publish(new LevelCompletedEvent("clean", "clear-1", 1, 1));
        assertNotNull(this.service.getUnlockTime(Achievement.STAGE_PIONEER));
        assertNotNull(this.service.getUnlockTime(Achievement.UNTOUCHABLE));
        assertNotNull(this.service.getUnlockTime(Achievement.SHARPSHOOTER), "19/20 hits");
    }

    @Test
    void missesSharingTheShotFlightIdCount() {
        GameplayEventPublisher events = stage("misses");
        for (int i = 0; i < 20; i++) {
            events.publish(new ShotFiredEvent("misses", "flight-" + i));
            if (i < 5)
                events.publish(new BulletMissedEvent("misses", "flight-" + i));
        }
        events.publish(new LevelCompletedEvent("misses", "clear-1", 1, 1));
        assertNull(this.service.getUnlockTime(Achievement.SHARPSHOOTER), "15/20 = 75%");
    }

    @Test
    void aLostLifeBlocksUntouchable() {
        GameplayEventPublisher events = stage("hit");
        events.publish(new PlayerHitEvent("hit", "damage-1", 1));
        events.publish(new LevelCompletedEvent("hit", "clear-1", 1, 1));
        assertNotNull(this.service.getUnlockTime(Achievement.STAGE_PIONEER));
        assertNull(this.service.getUnlockTime(Achievement.UNTOUCHABLE));
    }
}
