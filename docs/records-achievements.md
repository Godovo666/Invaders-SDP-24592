# Records & Achievements: Development and Verification

The local implementation covers team requirements 3.1–3.7. Its initial integration baseline combined course main `f476f5b` (2026-10-15) with team main `2d5ce71`, preserving Campaign mode, multiple waves, items, Infinite Mode, Settings, BGM, and audio caching. The formal acceptance criteria remain defined in [`teams/Chinese_can_fly.md`](../teams/Chinese_can_fly.md).

## Usage

- On the title screen, use Up/Down to select **Records & Achievements**, then press Space to open it. Records uses screen code 9, preserving the Infinite Mode shortcut I and screen code 8.
- Use Left/Right to switch between **Run Records** and **Achievements**. On the Achievements tab, use Up/Down to browse four achievements per page. Press Escape or Space to return to the menu.
- When an achievement unlocks during gameplay, a notification appears at the top of the HUD for approximately three seconds. The results screen lists all achievements unlocked during that run.
- The profile is stored at `.space-invaders/records-achievements.properties` under the user's home directory. Run records and achievement unlock times are saved together; personal bests are recalculated from the complete record history.

## 60-Second Survival Challenge Achievement

**Survival Champion** (`survival_challenge`) unlocks on the first victory in
the 60-Second Survival mode introduced by PR #15. The opening countdown does
not count. A fatal collision in the final active frame, death before the deadline, or leaving with Escape does not unlock
it. This is separate from **Still Flying**, which tracks 60 active seconds in
a regular run.

The first victory plays the achievement sound and displays the unlock on the
challenge result screen. Later victories do not repeat the unlock. Its unlock
time is saved in the existing local profile and appears in Records &
Achievements after restarting. Challenge scores remain outside ordinary run
history, personal bests, rankings, and currency rewards.

Regression coverage is in `SurvivalChallengeTest` and `SurvivalAchievementTest`:
the 59,999/60,000 ms boundary, a collision at the winning deadline, a fatal
hit, leaving during the countdown, retry, persistence, duplicate victories,
and separation from regular-run achievements and notifications.

## Completionist Achievement

**Completionist** (`all_achievements`) unlocks once a fixed set of six achievements
has been earned in the same local profile: First Flight, First Contact, Ace Pilot,
Still Flying, Top That and Survival Champion. Style achievements from 3.9, hidden
titles and later additions do not change its requirements or progress denominator.
It does not require itself. The final prerequisite may be earned in a regular
run or the survival challenge. Its entry displays **Progress: X/6**, counting
only the six prerequisites, and keeps the unlock date visible after completion.
A regular run queues the normal HUD notice and
includes Completionist in its results; a challenge victory lists both new
achievements on its result screen without adding regular-run notifications.

Existing profiles that already have all six prerequisites receive Completionist
on load, using the latest prerequisite unlock time. This backfill is saved
without replaying old notifications or changing records or existing unlock
times. Profiles missing any prerequisite keep Completionist locked. The
existing version-1 profile format is preserved. Unrelated later achievements do
not affect the backfilled unlock date.

The authoritative requirements are 3.11 and 3.12 in
[`teams/Chinese_can_fly.md`](../teams/Chinese_can_fly.md), tracked by
[KAN-31](https://mioyoung0428.atlassian.net/browse/KAN-31). The achievement enum
order intentionally puts Survival Champion before Top That; saved IDs are unchanged.

`CompletionistAchievementTest` covers each of the six possible final
prerequisites, one-time unlocks, notification routing, persistence and older
profiles. `PlayerRecordsPaginationTest` checks page wrapping, tab reset and
return navigation. PR #16 is synchronized with the merged PR #15, preserving
its collision-before-victory rule and held-Escape navigation fix.

## Team Theme BGM (KAN-38)

- Opening **Records & Achievements** plays the team theme, "中国人能飞 (Chinese Can Fly)", in a loop. The returning title screen restores the menu music.
- A line above the profile status shows `BGM: Chinese Can Fly`. It alternates red and gold at roughly the track's tempo (about 106 BPM, estimated) while two ships bob beside it. The animation is not synchronized with the audio clock.
- On the Campaign or Infinite Mode results screen, a run that strictly beats the previous personal best plays the team theme instead of the victory or defeat music. A first run or a tie keeps the existing music. The 60-Second Survival result screen is unchanged, because challenge scores are not run records.
- The track is `res/audio/bgm/music_chinese_can_fly.wav` (16-bit / 48 kHz stereo, about 117 s), converted to the mixer format on load. Its source and license are recorded in `res/audio/bgm/CREDITS.md`.
- `audio.TeamTheme` holds the track path and the celebration rule; `test/audio/TeamThemeTest.java` covers the rule and the asset.

## Local Data Protection

The profile uses a versioned UTF-8 Properties file. Writes run on a separate thread: the system writes a temporary file, reads it back for validation, preserves the previous valid backup, and replaces the primary profile. When loading a corrupt profile, it preserves a copy of the corrupt data and attempts to restore a backup. If neither the primary profile nor its backup can be read successfully, the program reports the problem and disables automatic writes so the original data is not overwritten with an empty profile.

Abandoning a run does not create a completed-run record; achievements already unlocked are queued for saving immediately. Completed runs are saved asynchronously without blocking the results screen. Exiting through the menu, closing the window, or pressing Alt+F4 waits up to ten seconds for the background save queue. Timeouts or failures are reported. Forced process termination or power loss can still lose progress that has not yet been written.

After backup recovery, the page and log report the recovery and warn that recent progress may have been lost. Backup updates also use a validated temporary file before replacement. If the backup cannot be updated, the current write is aborted and the existing valid primary profile is preserved.

## Gameplay Integration and Shared Interfaces

Campaign mode covers normal and special enemies defeated by bullets, Orbital Annihilator beams, or Chameleon Hull contact. Infinite Mode covers Zigzag enemies defeated by bullets. All of these paths connect to requirement 3.5 through `EnemyDefeatedEvent` and the shared `GameplayEventPublisher`. Each enemy retains a stable event ID, and the service ignores duplicate events. Shield absorption, escaped enemies, and player collisions in Infinite Mode do not count as enemy defeats. The current main branch has no Boss implementation; future valid defeat paths must also use this interface.

The Records page can be opened from the title menu and returns to it, preserving Settings navigation and the Infinite Mode shortcut. Both modes display HUD unlock notifications and a summary of achievements unlocked during the run. Campaign victory titles, Infinite Mode replay navigation, existing item rendering, and BGM transitions are preserved. The achievement proposed by Octopus for completing a Campaign stage for the first time is outside the five achievements registered for this project, so it is not added to the current achievement set.

## Verification

Run the following commands from the game repository root:

```powershell
powershell -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\build.ps1
powershell -NoProfile -ExecutionPolicy RemoteSigned -File .\scripts\test-records.ps1
```

The records tests cover field validation, active-time accounting, duplicate completion handling, boundary conditions for all five achievements, ranking order and the ten-entry limit, recovery after restart, backup-recovery warnings, preservation of original files when recovery is unavailable, protection of the valid primary profile when backup writes fail, and event handling after a run has closed.

Verification on 2026-10-15: the build succeeded with 60 Java source files; 104 records checks, 35 gameplay integration checks, and the existing course wave-list checks passed. The added checks call the actual collision handlers and cover normal and special enemies across the three defeat paths, repeated calls, shield absorption, Infinite Mode defeats/escapes/collisions, exclusion of countdowns and ending animations, abandonment, the 60-second achievement trigger, natural-death records, the I shortcut, and replay in both modes.

The tests also cover recovery of 80 queued records after a separate process exits, achievement-threshold rechecks on the final frame, and profile protection. Offscreen renders produced by the actual drawing code were inspected for rankings, achievements, failure results, Infinite Mode results, and a Campaign victory summary with all five achievements. Outputs are stored in the ignored `out/` directory. These checks do not establish that every stage has been manually played through, and the gameplay difficulty of the 20-defeat and 60-second thresholds has not been evaluated.

## Compatibility Boundaries and Team Workflow

The implementation preserves Campaign victory/failure detection, the multi-wave constructor, difficulty settings, configured controls, audio caching, BGM, items, player assets, and Settings. A complete Campaign run and an Infinite Mode run ending in natural death share the same record history and rankings. Pressing Escape to abandon Infinite Mode preserves the upstream results screen and already unlocked achievements, but does not create a completed-run record. Both modes exclude startup waiting and ending animations from active play duration. The current course main branch has no gameplay pause; future pause support must call `RunSession.stopActiveSegment` and `RunSession.startActiveSegment`.

Main-branch synchronization was handled in a separate internal team PR. The seven requirement PRs were developed as a dependency chain from 3.1 through 3.7; later PRs included prerequisite commits until the earlier PRs were merged. All internal PRs targeted `clover0409/Invaders-SDP-24592:main`, using the course repository as a read-only upstream source for synchronization.
