package screen;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import engine.Core;
import engine.GameSettings;
import engine.GameState;
import entity.Bullet;
import entity.BulletPool;
import entity.EnemyShip;
import entity.EnemyShipFormation;
import entity.Ship;
import records.Achievement;
import records.RecordsService;
import records.RunSession;

/** KAN-29: GameScreen forwards the special-ship defeat flag to the records service. */
class UfoHunterWiringTest {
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

    private GameScreen stage(final String runId) {
        this.service.startRun(runId);
        GameScreen game = new GameScreen(new GameState(1, 0, 3, 0, 0),
                new GameSettings(1, 1, 60, 2000), false, 448, 520, 60,
                new RunSession(runId));
        game.initialize();
        return game;
    }

    @SuppressWarnings("unchecked")
    private static void fireAt(final GameScreen game, final EnemyShip target) throws Exception {
        ((Set<Bullet>) get(game, "bullets")).add(BulletPool.getBullet(
                target.getPositionX() + 4, target.getPositionY() + 4, -4));
        call(game, "manageCollisions");
    }

    @Test
    void regularEnemyDoesNotUnlockUfoHunter() throws Exception {
        GameScreen game = stage("regular");
        fireAt(game, ((EnemyShipFormation) get(game, "enemyShipFormation")).iterator().next());
        assertNotNull(this.service.getUnlockTime(Achievement.FIRST_ENEMY));
        assertNull(this.service.getUnlockTime(Achievement.UFO_HUNTER));
    }

    @Test
    void shootingTheSpecialShipUnlocksUfoHunter() throws Exception {
        GameScreen game = stage("ufo");
        Ship player = (Ship) get(game, "ship");
        EnemyShip special = new EnemyShip();
        special.setPositionX(player.getPositionX());
        special.setPositionY(80);
        set(get(game, "bonusEnemyManager"), "bonusShip", special);
        fireAt(game, special);
        assertNotNull(this.service.getUnlockTime(Achievement.UFO_HUNTER));
    }

    private static Object get(final Object target, final String name) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void set(final Object target, final String name, final Object value)
            throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void call(final Object target, final String name) throws Exception {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }
}
