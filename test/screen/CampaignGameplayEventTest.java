package screen;

import java.awt.Canvas;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import engine.ControlsConfig;
import engine.Core;
import engine.GameSettings;
import engine.GameState;
import entity.Bullet;
import entity.BulletPool;
import event.BulletMissedEvent;
import event.GameplayEventListener;
import event.PlayerHitEvent;
import event.ShotFiredEvent;
import records.RunSession;

/** Verifies Campaign gameplay event publication and its time boundaries. */
public final class CampaignGameplayEventTest {
    private static final Canvas KEY_SOURCE = new Canvas();

    public static void main(final String[] args) throws Exception {
        System.setProperty("java.util.prefs.PreferencesFactory",
                InfiniteGameScreenControlsTest.MemoryPreferencesFactory.class
                        .getName());
        GameScreen game = new GameScreen(new GameState(1, 0, 3, 0, 0),
                new GameSettings(1, 1, 10000, 10000), false, 448, 520, 60,
                new RunSession("campaign-events"));
        game.initialize();
        game.inputDelay = Core.getCooldown(0);

        List<ShotFiredEvent> shots = new ArrayList<ShotFiredEvent>();
        List<BulletMissedEvent> misses = new ArrayList<BulletMissedEvent>();
        List<PlayerHitEvent> hits = new ArrayList<PlayerHitEvent>();
        game.getGameplayEvents().subscribe(ShotFiredEvent.class,
                new GameplayEventListener<ShotFiredEvent>() {
                    public void onEvent(final ShotFiredEvent event) { shots.add(event); }
                });
        game.getGameplayEvents().subscribe(BulletMissedEvent.class,
                new GameplayEventListener<BulletMissedEvent>() {
                    public void onEvent(final BulletMissedEvent event) { misses.add(event); }
                });
        game.getGameplayEvents().subscribe(PlayerHitEvent.class,
                new GameplayEventListener<PlayerHitEvent>() {
                    public void onEvent(final PlayerHitEvent event) { hits.add(event); }
                });

        key(game, ControlsConfig.getKey(ControlsConfig.FIRE), true);
        try {
            game.update();
        } finally {
            key(game, ControlsConfig.getKey(ControlsConfig.FIRE), false);
        }
        check(!shots.isEmpty() && "campaign-events".equals(shots.get(0).getRunId()),
                "Campaign publishes an identified event for an actual shot");

        @SuppressWarnings("unchecked")
        Set<Bullet> bullets = (Set<Bullet>) field(game, "bullets");
        Bullet missed = BulletPool.getBullet(70, 41, -4, Bullet.Owner.PLAYER);
        String flightId = missed.getFlightId();
        bullets.add(missed);
        invoke(game, "cleanBullets");
        check(misses.size() == 1 && flightId.equals(misses.get(0).getEventId()),
                "A player bullet leaving the campaign play area publishes one miss");

        check(game.damagePlayer(1, "event test"), "Test hit was accepted");
        check(hits.size() == 1 && hits.get(0).getDamage() == 1,
                "An accepted Campaign hit publishes one player-hit event");

        set(game, "levelFinished", true);
        Bullet duringEnding = BulletPool.getBullet(70, 41, -4, Bullet.Owner.PLAYER);
        bullets.add(duringEnding);
        invoke(game, "cleanBullets");
        check(misses.size() == 1,
                "The ending animation does not publish new miss events");
        System.out.println("Campaign gameplay event checks passed.");
    }

    private static void key(final GameScreen screen, final int code,
            final boolean pressed) {
        KeyEvent event = new KeyEvent(KEY_SOURCE,
                pressed ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED,
                System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED);
        if (pressed) screen.inputManager.keyPressed(event);
        else screen.inputManager.keyReleased(event);
    }

    private static Object field(final Object target, final String name)
            throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void set(final Object target, final String name,
            final Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static void invoke(final Object target, final String name)
            throws Exception {
        Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private static void check(final boolean condition, final String message) {
        if (!condition) throw new AssertionError(message);
    }
}
