package screen;

import java.awt.Canvas;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

import engine.ControlsConfig;
import engine.Core;
import engine.GameState;
import entity.Ship;
import entity.Bullet;
import entity.BulletPool;
import event.BulletMissedEvent;
import event.GameplayEventListener;
import event.PlayerHitEvent;
import event.ShotFiredEvent;
import records.RunSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Run in a fresh JVM. Uses memory-only preferences, never real user bindings. */
public final class InfiniteGameScreenControlsTest {
    private static final Canvas KEY_SOURCE = new Canvas();

    public static void main(final String[] args) throws Exception {
        System.setProperty("java.util.prefs.PreferencesFactory",
                MemoryPreferencesFactory.class.getName());
        check(Preferences.userRoot() instanceof MemoryPreferences,
                "Run in a fresh JVM to isolate preferences");

        InfiniteGameScreen defaults = screen();
        Ship defaultShip = ship(defaults);
        int x = defaultShip.getPositionX();
        press(defaults, KeyEvent.VK_RIGHT);
        check(defaultShip.getPositionX() == x + defaultShip.getSpeed(),
                "Default right key did not move");
        press(defaults, KeyEvent.VK_LEFT);
        check(defaultShip.getPositionX() == x, "Default left key did not move");
        press(defaults, KeyEvent.VK_SPACE);
        check(defaults.getGameState().getBulletsShot() == 1,
                "Default fire key did not shoot");

        ControlsConfig.setKey(ControlsConfig.LEFT, KeyEvent.VK_J);
        ControlsConfig.setKey(ControlsConfig.RIGHT, KeyEvent.VK_L);
        ControlsConfig.setKey(ControlsConfig.FIRE, KeyEvent.VK_F);
        InfiniteGameScreen custom = screen();
        Ship customShip = ship(custom);
        x = customShip.getPositionX();
        for (int key : new int[] { KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT,
                KeyEvent.VK_A, KeyEvent.VK_D, KeyEvent.VK_SPACE }) {
            press(custom, key);
            check(customShip.getPositionX() == x,
                    "Old movement binding still active: " + key);
            check(custom.getGameState().getBulletsShot() == 0,
                    "Old fire binding still active");
        }
        press(custom, KeyEvent.VK_J);
        check(customShip.getPositionX() == x - customShip.getSpeed(),
                "Custom left key did not move");
        press(custom, KeyEvent.VK_L);
        check(customShip.getPositionX() == x, "Custom right key did not move");
        press(custom, KeyEvent.VK_F);
        check(custom.getGameState().getBulletsShot() == 1,
                "Custom fire key did not shoot");

        verifyRunEvents();

        customShip.setPositionX(1);
        press(custom, KeyEvent.VK_J);
        check(customShip.getPositionX() == 1, "Crossed left border");
        int rightEdge = custom.getWidth() - 1 - customShip.getWidth();
        customShip.setPositionX(rightEdge);
        press(custom, KeyEvent.VK_L);
        check(customShip.getPositionX() == rightEdge, "Crossed right border");

        InfiniteGameScreen destroyed = screen();
        Ship destroyedShip = ship(destroyed);
        destroyedShip.destroy();
        x = destroyedShip.getPositionX();
        press(destroyed, KeyEvent.VK_L);
        press(destroyed, KeyEvent.VK_F);
        check(destroyedShip.getPositionX() == x
                && destroyed.getGameState().getBulletsShot() == 0,
                "Destroyed ship accepted controls");

        InfiniteGameScreen quitting = screen();
        quitting.inputDelay = Core.getCooldown(0);
        quitting.isRunning = true;
        key(quitting, KeyEvent.VK_ESCAPE, true);
        try {
            quitting.update();
        } finally {
            key(quitting, KeyEvent.VK_ESCAPE, false);
        }
        check(!quitting.isRunning, "Escape no longer exits the run");
        System.out.println("Infinite Mode controls checks passed.");
    }

    private static void verifyRunEvents() throws Exception {
        InfiniteGameScreen recorded = new InfiniteGameScreen(
                new GameState(1, 0, 3, 0, 0), 448, 520, 60,
                new RunSession("event-run"));
        recorded.initialize();
        recorded.inputDelay = Core.getCooldown(0);
        final List<ShotFiredEvent> shots = new ArrayList<ShotFiredEvent>();
        final List<BulletMissedEvent> misses = new ArrayList<BulletMissedEvent>();
        final List<PlayerHitEvent> hits = new ArrayList<PlayerHitEvent>();
        recorded.getGameplayEvents().subscribe(ShotFiredEvent.class,
                new GameplayEventListener<ShotFiredEvent>() {
                    public void onEvent(final ShotFiredEvent event) { shots.add(event); }
                });
        recorded.getGameplayEvents().subscribe(BulletMissedEvent.class,
                new GameplayEventListener<BulletMissedEvent>() {
                    public void onEvent(final BulletMissedEvent event) { misses.add(event); }
                });
        recorded.getGameplayEvents().subscribe(PlayerHitEvent.class,
                new GameplayEventListener<PlayerHitEvent>() {
                    public void onEvent(final PlayerHitEvent event) { hits.add(event); }
                });

        press(recorded, ControlsConfig.getKey(ControlsConfig.FIRE));
        check(shots.size() == 1 && "event-run".equals(shots.get(0).getRunId()),
                "Infinite Mode publishes one identified event for a fired shot");
        String flightId = shots.get(0).getEventId();

        @SuppressWarnings("unchecked")
        Set<Bullet> bullets = (Set<Bullet>) field(recorded, "bullets");
        Bullet missed = BulletPool.getBullet(80, 41, -4, Bullet.Owner.PLAYER);
        String missedFlightId = missed.getFlightId();
        bullets.add(missed);
        invoke(recorded, "cleanBullets");
        check(misses.size() == 1 && missedFlightId.equals(misses.get(0).getEventId()),
                "Only a player bullet leaving the play area publishes a miss");
        check(!flightId.equals(missedFlightId),
                "Different bullet flights have different stable event IDs");

        Ship player = ship(recorded);
        @SuppressWarnings("unchecked")
        Set<Bullet> enemyBullets = (Set<Bullet>) field(recorded, "enemyBullets");
        enemyBullets.add(BulletPool.getBullet(player.getPositionX() + player.getWidth() / 2,
                player.getPositionY(), 4, Bullet.Owner.ENEMY));
        invoke(recorded, "manageCollisions");
        check(hits.size() == 1 && hits.get(0).getDamage() == 1,
                "An accepted Infinite Mode collision publishes one player-hit event");

        InfiniteGameScreen countdown = new InfiniteGameScreen(
                new GameState(1, 0, 3, 0, 0), 448, 520, 60,
                new RunSession("countdown-run"));
        countdown.initialize();
        final List<ShotFiredEvent> countdownShots = new ArrayList<ShotFiredEvent>();
        countdown.getGameplayEvents().subscribe(ShotFiredEvent.class,
                new GameplayEventListener<ShotFiredEvent>() {
                    public void onEvent(final ShotFiredEvent event) { countdownShots.add(event); }
                });
        press(countdown, ControlsConfig.getKey(ControlsConfig.FIRE));
        check(countdownShots.isEmpty(), "The countdown does not publish a shot event");
    }

    private static Object field(final Object target, final String name) throws Exception {
        Field result = target.getClass().getDeclaredField(name);
        result.setAccessible(true);
        return result.get(target);
    }

    private static void invoke(final Object target, final String name) throws Exception {
        java.lang.reflect.Method method = target.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    private static InfiniteGameScreen screen() {
        InfiniteGameScreen screen = new InfiniteGameScreen(
                new GameState(1, 0, 3, 0, 0), 448, 520, 60);
        screen.initialize();
        return screen;
    }

    private static Ship ship(final InfiniteGameScreen screen) throws Exception {
        Field field = InfiniteGameScreen.class.getDeclaredField("ship");
        field.setAccessible(true);
        return (Ship) field.get(screen);
    }

    private static void press(final InfiniteGameScreen screen, final int code) {
        key(screen, code, true);
        try {
            screen.updatePlayerControls();
        } finally {
            key(screen, code, false);
        }
    }

    private static void key(final InfiniteGameScreen screen, final int code,
            final boolean pressed) {
        KeyEvent event = new KeyEvent(KEY_SOURCE,
                pressed ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED,
                System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED);
        if (pressed) {
            screen.inputManager.keyPressed(event);
        } else {
            screen.inputManager.keyReleased(event);
        }
    }

    private static void check(final boolean condition, final String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /** Public factory so Preferences can instantiate it in the test JVM. */
    public static final class MemoryPreferencesFactory implements PreferencesFactory {
        private final Preferences user = new MemoryPreferences(null, "");
        private final Preferences system = new MemoryPreferences(null, "");

        public Preferences userRoot() {
            return user;
        }

        public Preferences systemRoot() {
            return system;
        }
    }

    private static final class MemoryPreferences extends AbstractPreferences {
        private final Map<String, String> values = new HashMap<String, String>();
        private final Map<String, MemoryPreferences> children =
                new HashMap<String, MemoryPreferences>();

        MemoryPreferences(final AbstractPreferences parent, final String name) {
            super(parent, name);
        }

        protected void putSpi(final String key, final String value) { values.put(key, value); }
        protected String getSpi(final String key) { return values.get(key); }
        protected void removeSpi(final String key) { values.remove(key); }
        protected void removeNodeSpi() { values.clear(); }
        protected String[] keysSpi() { return values.keySet().toArray(new String[0]); }
        protected String[] childrenNamesSpi() { return children.keySet().toArray(new String[0]); }
        protected AbstractPreferences childSpi(final String name) {
            if (!children.containsKey(name)) {
                children.put(name, new MemoryPreferences(this, name));
            }
            return children.get(name);
        }
        protected void syncSpi() { }
        protected void flushSpi() { }
    }

    private InfiniteGameScreenControlsTest() {
    }
}
