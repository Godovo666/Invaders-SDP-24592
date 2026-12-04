package screen;

import java.awt.event.KeyEvent;

import audio.AudioManager;
import audio.TeamTheme;
import records.RecordsService;
import engine.DrawManager;

/**
 * Local browsing page for completed runs and achievements. Plays the
 * "Chinese can fly" team theme (KAN-38); the title screen restores the menu
 * music when the player returns.
 */
public final class PlayerRecordsScreen extends Screen {
    private final RecordsService service;
    private final String nowPlaying;
    private final long openedAt;
    private int tab;
    private int achievementPage;
    private long nextInputAt;

    public PlayerRecordsScreen(final int width, final int height,
            final int fps, final RecordsService service) {
        super(width, height, fps);
        this.service = service;
        this.returnCode = 1;
        TeamTheme.play();
        this.nowPlaying = TeamTheme.NOW_PLAYING;
        this.openedAt = System.currentTimeMillis();
    }

    @Override
    public int run() {
        super.run();
        return this.returnCode;
    }

    protected void update() {
        super.update();
        this.drawManager.initDrawing(this);
        this.drawManager.drawRecordsPage(this, this.service, this.tab, this.achievementPage);
        this.drawManager.drawNowPlaying(this, this.nowPlaying,
                System.currentTimeMillis() - this.openedAt);
        this.drawManager.completeDrawing(this);
        if (!this.inputDelay.checkFinished()
                || System.currentTimeMillis() < this.nextInputAt)
            return;
        if (this.inputManager.isKeyDown(KeyEvent.VK_ESCAPE)
                || this.inputManager.isKeyDown(KeyEvent.VK_SPACE)) {
            AudioManager.playSFX("audio/sfx/menu_back.wav");
            this.returnCode = 1;
            this.isRunning = false;
        } else if (this.inputManager.isKeyDown(KeyEvent.VK_LEFT)
                || this.inputManager.isKeyDown(KeyEvent.VK_RIGHT)) {
            this.tab = 1 - this.tab;
            this.achievementPage = 0;
            this.nextInputAt = System.currentTimeMillis() + 250;
            AudioManager.playSFX("audio/sfx/menu_move.wav");
        } else if (this.tab == 1 && (this.inputManager.isKeyDown(KeyEvent.VK_UP)
                || this.inputManager.isKeyDown(KeyEvent.VK_DOWN))) {
            int pages = DrawManager.getAchievementPageCount();
            int direction = this.inputManager.isKeyDown(KeyEvent.VK_UP) ? -1 : 1;
            this.achievementPage = (this.achievementPage + direction + pages) % pages;
            this.nextInputAt = System.currentTimeMillis() + 250;
            AudioManager.playSFX("audio/sfx/menu_move.wav");
        }
    }
}
