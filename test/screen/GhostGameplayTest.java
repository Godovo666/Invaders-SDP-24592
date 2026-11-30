package screen;

import static org.junit.jupiter.api.Assertions.*;

import engine.Core;
import engine.GameSettings;
import engine.GameState;
import event.EnemyDefeatedEvent;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import records.*;

class GhostGameplayTest {
    @TempDir Path directory;

    @Test void campaignSamplesActiveFramesAndRejectsEventsDuringEnding() throws Exception {
        RecordsService service = new RecordsService(directory.resolve("profile"));
        Field global = field(Core.class, "recordsService");
        Object previous = global.get(null);
        global.set(null, service);
        try {
            RunSession session = new RunSession("campaign", RunMode.CAMPAIGN);
            service.startRun(session.getRunId());
            GameScreen game = new GameScreen(new GameState(1, 0, 3, 0, 0),
                    new GameSettings(1, 1, 1000, 10000), false, 448, 520, 60, session);
            game.initialize();
            game.update();
            assertEquals(0, session.getActiveDurationMillis(System.nanoTime()));
            field(Screen.class, "inputDelay").set(game, Core.getCooldown(0));
            game.update();
            field(RunSession.class, "activeDurationNanos").setLong(session, 200_000_000);
            game.update();
            field(GameScreen.class, "levelFinished").setBoolean(game, true);
            session.stopActiveSegment(System.nanoTime());
            game.getGameplayEvents().publish(new EnemyDefeatedEvent(session.getRunId(), "late"));
            assertNull(service.getUnlockTime(Achievement.FIRST_ENEMY));
            game.update();
            RunRecord run = session.finish(0, 0, 1);
            List<GhostTrack.Sample> samples = session.getGhostTrack().orElseThrow().getSamples();
            assertTrue(samples.size() >= 3);
            assertEquals(RunMode.CAMPAIGN, run.getMode());
            assertTrue(service.completeRunWithComparison(run, session.getGhostTrack()).isPresent());
            assertTrue(service.getGhost(RunMode.CAMPAIGN).isPresent());
            assertTrue(service.getGhost(RunMode.INFINITE).isEmpty());
        } finally { global.set(null, previous); service.close(); }
    }

    @Test void infiniteSamplesButEscapeNeverProducesACompletedGhost() throws Exception {
        RecordsService service = new RecordsService(directory.resolve("profile"));
        Field global = field(Core.class, "recordsService");
        Object previous = global.get(null);
        global.set(null, service);
        boolean[] keys = (boolean[]) field(engine.InputManager.class, "keys").get(null);
        try {
            RunSession session = new RunSession("infinite", RunMode.INFINITE);
            service.startRun(session.getRunId());
            InfiniteGameScreen game = new InfiniteGameScreen(new GameState(1, 0, 3, 0, 0),
                    448, 520, 60, session);
            game.initialize();
            game.update();
            assertEquals(0, session.getActiveDurationMillis(System.nanoTime()));
            field(Screen.class, "inputDelay").set(game, Core.getCooldown(0));
            game.update();
            field(RunSession.class, "activeDurationNanos").setLong(session, 200_000_000);
            game.update();
            keys[java.awt.event.KeyEvent.VK_ESCAPE] = true;
            game.update();
            assertTrue(game.isAbandoned());
            assertTrue(session.getGhostTrack().isEmpty());
            assertEquals(0, service.getRecordCount());
            assertTrue(service.getGhost(RunMode.INFINITE).isEmpty());
        } finally {
            keys[java.awt.event.KeyEvent.VK_ESCAPE] = false;
            global.set(null, previous);
            service.close();
        }
    }

    @Test void naturalInfiniteEndProducesGhostAndRejectsEndingEvents() throws Exception {
        RecordsService service = new RecordsService(directory.resolve("profile"));
        Field global = field(Core.class, "recordsService");
        Object previous = global.get(null);
        global.set(null, service);
        try {
            RunSession session = new RunSession("infinite", RunMode.INFINITE);
            service.startRun(session.getRunId());
            InfiniteGameScreen game = new InfiniteGameScreen(new GameState(1, 0, 3, 0, 0),
                    448, 520, 60, session);
            game.initialize();
            field(Screen.class, "inputDelay").set(game, Core.getCooldown(0));
            game.update();
            field(RunSession.class, "activeDurationNanos").setLong(session, 200_000_000);
            field(InfiniteGameScreen.class, "lives").setInt(game, 0);
            game.update();
            long end = session.getActiveDurationMillis(System.nanoTime());
            game.getGameplayEvents().publish(new EnemyDefeatedEvent(session.getRunId(), "late"));
            assertNull(service.getUnlockTime(Achievement.FIRST_ENEMY));
            game.update();
            assertEquals(end, session.getActiveDurationMillis(System.nanoTime()));
            RunRecord run = session.finish(0, 0, 1);
            assertTrue(session.getGhostTrack().orElseThrow().getSamples().size() >= 3);
            assertTrue(service.completeRunWithComparison(run, session.getGhostTrack()).isPresent());
            assertTrue(service.getGhost(RunMode.INFINITE).isPresent());
        } finally { global.set(null, previous); service.close(); }
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
