package screen;

import java.awt.event.KeyEvent;

import audio.AudioManager;
import audio.TeamTheme;
import records.RecordsService;
import records.RunRecord;
import java.util.List;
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
    private int selectedRun;
    private RunRecord report;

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
        this.drawManager.drawRecordsPage(this, this.service, this.tab, this.achievementPage,
                this.report, this.selectedRun);
        this.drawManager.drawNowPlaying(this, this.nowPlaying,
                System.currentTimeMillis() - this.openedAt);
        this.drawManager.completeDrawing(this);
        if (!this.inputDelay.checkFinished()
                || System.currentTimeMillis() < this.nextInputAt)
            return;
        if (this.inputManager.isKeyDown(KeyEvent.VK_ESCAPE)
                || this.inputManager.isKeyDown(KeyEvent.VK_SPACE)) {
            if (this.report != null) {
                this.report = null;
                this.nextInputAt = System.currentTimeMillis() + 250;
                return;
            }
            AudioManager.playSFX("audio/sfx/menu_back.wav");
            this.returnCode = 1;
            this.isRunning = false;
        } else if (this.tab == 0 && this.report == null
                && this.inputManager.isKeyDown(KeyEvent.VK_ENTER)) {
            List<RunRecord> runs = this.service.getTopRuns();
            if (!runs.isEmpty()) this.report = runs.get(Math.max(0,
                    Math.min(this.selectedRun, runs.size() - 1)));
            this.nextInputAt = System.currentTimeMillis() + 250;
        } else if (this.tab == 0 && this.report == null
                && (this.inputManager.isKeyDown(KeyEvent.VK_UP)
                || this.inputManager.isKeyDown(KeyEvent.VK_DOWN))) {
            int size = this.service.getTopRuns().size();
            if (size > 0) {
                int direction = this.inputManager.isKeyDown(KeyEvent.VK_UP) ? -1 : 1;
                this.selectedRun = (this.selectedRun + direction + size) % size;
            }
            this.nextInputAt = System.currentTimeMillis() + 250;
            AudioManager.playSFX("audio/sfx/menu_move.wav");
        } else if (this.inputManager.isKeyDown(KeyEvent.VK_LEFT)
                || this.inputManager.isKeyDown(KeyEvent.VK_RIGHT)) {
            this.tab = 1 - this.tab;
            this.report = null;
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
