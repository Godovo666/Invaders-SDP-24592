package records;

import static org.junit.jupiter.api.Assertions.*;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Exercises the production service against an enum with a future achievement added. */
class CompletionistExtensionTest {
    @TempDir Path directory;

    @ParameterizedTest
    @CsvSource({ "false,false", "true,false", "false,true", "true,true" })
    void futureAchievementsDoNotChangeProgressEligibilityOrUnlockDate(
            boolean futureUnlocked, boolean alreadyUnlocked) throws Exception {
        Path variant = directory.resolve("variant");
        Path source = variant.resolve("records/Achievement.java");
        Files.createDirectories(source.getParent());
        StringBuilder enumSource = new StringBuilder("package records; public enum Achievement {");
        for (Achievement achievement : Achievement.values())
            enumSource.append(achievement.name()).append("(\"").append(achievement.getId()).append("\"),");
        enumSource.append("FUTURE_STYLE(\"future_style\"); private final String id; "
                + "Achievement(String id){this.id=id;} public String getId(){return id;} "
                + "public String getName(){return name();} public String getCondition(){return id;} "
                + "public static Achievement fromId(String id){for(Achievement a:values()) "
                + "if(a.id.equals(id))return a; return null;} }");
        Files.writeString(source, enumSource);
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "This regression test requires the build JDK");
        assertEquals(0, compiler.run(null, null, null, "-d", variant.toString(), source.toString()));

        Path profile = directory.resolve("profile.properties");
        Map<String, Long> earned = new java.util.LinkedHashMap<>();
        for (Achievement prerequisite : new Achievement[] { Achievement.FIRST_RUN,
                Achievement.FIRST_ENEMY, Achievement.TWENTY_ENEMIES, Achievement.SIXTY_SECONDS,
                Achievement.BEAT_HIGH_SCORE, Achievement.SURVIVAL_CHALLENGE })
            earned.put(prerequisite.getId(), 1000L);
        if (futureUnlocked) earned.put("future_style", 9000L);
        if (alreadyUnlocked) earned.put("all_achievements", 2000L);
        StringBuilder properties = new StringBuilder("version=1\nrecord.count=0\nachievement.count="
                + earned.size() + "\n");
        int index = 0;
        for (var entry : earned.entrySet()) {
            properties.append("achievement.").append(index).append(".id=").append(entry.getKey()).append('\n');
            properties.append("achievement.").append(index++).append(".unlocked=").append(entry.getValue()).append('\n');
        }
        Files.writeString(profile, properties);

        URL productionClasses = RecordsService.class.getProtectionDomain().getCodeSource().getLocation();
        try (URLClassLoader loader = new URLClassLoader(new URL[] { variant.toUri().toURL(), productionClasses },
                ClassLoader.getPlatformClassLoader())) {
            Class<?> serviceType = loader.loadClass("records.RecordsService");
            Class<?> achievementType = loader.loadClass("records.Achievement");
            Object service = serviceType.getConstructor(Path.class).newInstance(profile);
            try {
                assertEquals(false, serviceType.getMethod("isWritesBlocked").invoke(service));
                assertEquals(6, serviceType.getMethod("getCompletionistTarget").invoke(null));
                assertEquals(6, serviceType.getMethod("getCompletionistProgress").invoke(service));
                Object completionist = achievementType.getField("ALL_ACHIEVEMENTS").get(null);
                assertEquals(alreadyUnlocked ? 2000L : 1000L,
                        serviceType.getMethod("getUnlockTime", achievementType).invoke(service, completionist));
                assertNull(serviceType.getMethod("pollNotification").invoke(service));
            } finally { serviceType.getMethod("close").invoke(service); }
        }
        String saved = Files.readString(profile);
        if (futureUnlocked) assertTrue(saved.contains("future_style"));
    }
}
