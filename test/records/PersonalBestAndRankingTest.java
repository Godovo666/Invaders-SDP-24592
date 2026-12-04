package records;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * KAN-10: requirement 3.2 (personal bests only move up) and 3.3 (top ten by score,
 * ties by earlier completion time, then run ID, with an empty state).
 */
class PersonalBestAndRankingTest {
    @TempDir Path directory;
    private Path profile;
    private RecordsService service;

    @BeforeEach
    void open() {
        profile = directory.resolve("profile.properties");
        service = new RecordsService(profile);
    }

    @AfterEach
    void close() {
        service.close();
    }

    @Test
    void anEmptyProfileHasNoRankingAndZeroBests() {
        assertEquals(0, service.getRecordCount());
        assertTrue(service.getTopRuns().isEmpty(), "The Records page shows its empty state");
        assertEquals(0, service.getHighestScore());
        assertEquals(0, service.getMostEnemiesDefeated());
        assertEquals(0L, service.getLongestSurvivalMillis());
    }

    @Test
    void eachBestMovesIndependentlyAndOnlyUpward() {
        service.completeRun(new RunRecord("score", 500, 3, 20_000, 1));
        service.completeRun(new RunRecord("enemies", 100, 12, 10_000, 2));
        service.completeRun(new RunRecord("survival", 50, 1, 90_000, 3));
        assertEquals(500, service.getHighestScore());
        assertEquals(12, service.getMostEnemiesDefeated());
        assertEquals(90_000L, service.getLongestSurvivalMillis());

        service.completeRun(new RunRecord("lower", 499, 11, 89_999, 4));
        service.completeRun(new RunRecord("equal", 500, 12, 90_000, 5));
        assertEquals(500, service.getHighestScore(), "Lower or equal scores keep the best");
        assertEquals(12, service.getMostEnemiesDefeated(), "Lower or equal kills keep the best");
        assertEquals(90_000L, service.getLongestSurvivalMillis(), "Lower or equal times keep the best");

        service.completeRun(new RunRecord("higher", 501, 13, 90_001, 6));
        assertEquals(501, service.getHighestScore());
        assertEquals(13, service.getMostEnemiesDefeated());
        assertEquals(90_001L, service.getLongestSurvivalMillis());
    }

    @Test
    void fewerThanTenRunsAreAllShownInScoreOrder() {
        service.completeRun(new RunRecord("mid", 200, 0, 0, 1));
        service.completeRun(new RunRecord("low", -10, 0, 0, 2));
        service.completeRun(new RunRecord("high", 300, 0, 0, 3));
        assertEquals(List.of("high", "mid", "low"), ids(service.getTopRuns()));
    }

    @Test
    void moreThanTenRunsKeepOnlyTheTopTen() {
        for (int i = 0; i < 15; i++)
            service.completeRun(new RunRecord("run-" + i, i * 10, 0, 0, 100 + i));
        List<RunRecord> top = service.getTopRuns();
        assertEquals(10, top.size());
        assertEquals("run-14", top.get(0).getRunId());
        assertEquals("run-5", top.get(9).getRunId(), "The five lowest scores drop off");
        assertEquals(15, service.getRecordCount(), "History keeps every run; only the list is capped");
    }

    @Test
    void tiesSortByEarlierCompletionThenRunId() {
        service.completeRun(new RunRecord("later", 100, 0, 0, 50));
        service.completeRun(new RunRecord("b-same-time", 100, 0, 0, 10));
        service.completeRun(new RunRecord("a-same-time", 100, 0, 0, 10));
        service.completeRun(new RunRecord("winner", 101, 0, 0, 99));
        assertEquals(List.of("winner", "a-same-time", "b-same-time", "later"),
                ids(service.getTopRuns()));
    }

    @Test
    void aTieAtTheTenthPlaceKeepsTheEarlierRun() {
        for (int i = 0; i < 9; i++)
            service.completeRun(new RunRecord("top-" + i, 1000 + i, 0, 0, i + 1));
        service.completeRun(new RunRecord("tenth-late", 5, 0, 0, 200));
        service.completeRun(new RunRecord("tenth-early", 5, 0, 0, 100));
        List<String> top = ids(service.getTopRuns());
        assertEquals(10, top.size());
        assertEquals("tenth-early", top.get(9));
        assertTrue(!top.contains("tenth-late"));
    }

    @Test
    void rankingAndBestsAreTheSameAfterRestart() {
        service.completeRun(new RunRecord("b", 100, 4, 5_000, 10));
        service.completeRun(new RunRecord("a", 100, 9, 1_000, 10));
        service.completeRun(new RunRecord("c", 300, 1, 70_000, 30));
        List<String> before = ids(service.getTopRuns());
        service.close();

        service = new RecordsService(profile);
        assertEquals(before, ids(service.getTopRuns()));
        assertEquals(List.of("c", "a", "b"), before);
        assertEquals(300, service.getHighestScore());
        assertEquals(9, service.getMostEnemiesDefeated());
        assertEquals(70_000L, service.getLongestSurvivalMillis());
    }

    private static List<String> ids(final List<RunRecord> runs) {
        List<String> ids = new ArrayList<String>();
        for (RunRecord run : runs)
            ids.add(run.getRunId());
        return ids;
    }
}
