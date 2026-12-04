# Mio task implementation and handoff / Mio 任务实现与交接

Date: 2026-11-30 (Asia/Seoul). Implementation base: team main `3832c37`.
Authoritative scope: [Chinese_can_fly.md](../teams/Chinese_can_fly.md), requirements 3.1, 3.5 and 3.8.

## Implemented behavior

- Campaign and Infinite Mode observe ship X and score on the `RunSession` active clock. Samples are placed at 0, 100, 200… milliseconds; countdowns, inactive segments and ending animations do not advance recording. A Campaign session and recorder survive stage transitions.
- For a delayed frame, X is linearly interpolated between observations. Score uses the last observed value until a new score is observed; it does not invent an earlier kill time. The completed record retains the exact final score and active duration, including any final partial sampling interval.
- Only an accepted completed run with a strictly higher score for its own mode submits a replacement ghost. Ties, lower scores, duplicate completions and abandoned sessions do not replace it. Survival Challenge has no regular RunSession and remains excluded.
- A ghost is returned only while its score matches that mode's highest known completed score. If a higher-scoring run has no usable recording (including sampling overflow), the old ghost is disabled immediately and after restart. Intermediate scores do not restore it; a later strictly higher best with a valid recording can. Tied runs leave the original best ghost valid. Files are retained rather than deleted.
- If the profile saves a new best but its ghost write fails, the matching in-memory track remains usable for that process. After restart, the old on-disk track is disabled against the saved mode best. Valid standalone ghost files remain evidence of a best score when the profile has no corresponding record; a higher profile best always takes precedence. Each mode is checked independently.
- `RunRecord.mode` is an optional addition to the version-1 profile. Legacy entries load as `UNKNOWN`; their scores and existing combined ranking/personal-best behavior stay intact. Their mode cannot be reconstructed. The first explicitly tagged completion establishes that mode's baseline.
- Ghost data is separate from the profile. The shared KAN-27 `GhostStore` validates a temporary versioned properties file before replacement. Invalid input is left on disk, and a failed replacement retains the previous recording. The records service rejects empty and oversized files before exposing a recording and keeps ghost writes on the existing background writer.
- Recording is bounded at 360,000 samples (10 hours at 100 ms). Exceeding the bound disables that run's ghost submission; normal completion remains available.
- Screen listeners ignore enemy-defeat events during ending/abandonment. Existing service deduplication still rejects repeated IDs, wrong runs, and events arriving after completion.

## Task evidence and remaining acceptance

| Task | Evidence in this PR | Remaining acceptance |
| --- | --- | --- |
| [KAN-3](https://mioyoung0428.atlassian.net/browse/KAN-3) | Automated inventory below; commands and results recorded for this branch | Manual full-run play and cross-team joint verification |
| [KAN-9](https://mioyoung0428.atlassian.net/browse/KAN-9) | Controlled active-clock test: 10 s active + 5 s inactive + 10 s active = 20 s; idempotent completion; duplicate, wrong-run and late events; Escape abandonment | Non-author review and manual gameplay acceptance |
| [KAN-16](https://mioyoung0428.atlassian.net/browse/KAN-16) | Current local event contract below and ending-boundary regression tests | Actual enemy/Boss counterpart names, acknowledgement and joint-test evidence |
| [KAN-26](https://mioyoung0428.atlassian.net/browse/KAN-26) | Recorder, both screen hooks, mode-specific high-score submission, persistence boundary and tests | Non-author review and gameplay acceptance |
| [KAN-23](https://mioyoung0428.atlassian.net/browse/KAN-23) | Explicit handoff boundaries below | Coordination and acceptance of all child tasks; this PR does not complete the extension epic |

No Jira task is marked done by this document. Automated/off-screen checks do not establish a manual full-game pass or cross-team agreement. No teammate acceptance or actual effort is inferred.

## Automated test inventory / 自动验证盘点

| Layer | Reproduction | Coverage / gap |
| --- | --- | --- |
| Ghost logic and storage | `./gradlew test --tests '*GhostRecordingTest'` | Interval boundaries, delayed frames, pauses, stage timeline, strict mode bests, restart, legacy profiles, duplicates, abandonment, corrupt/missing files, write failure, bounded recording |
| Best-ghost validity | `./gradlew test --tests '*GhostBestValidityTest'` | Both modes: overflow after a prior best, stale-file preservation, profile-save/ghost-write failure and restart, intermediate scores, mode isolation and recovery on a later valid best |
| Screen integration | `./gradlew test --tests '*GhostGameplayTest'` | Actual Campaign/Infinite update hooks, countdown exclusion, natural ending, Escape, and late-event rejection; headless/off-screen execution |
| Existing records/gameplay | `./gradlew testRecords` | RecordsSmokeTest, GameplayIntegrationTest and GameScreenWavesTest; existing records navigation/rendering and collision paths |
| Whole repository | `./gradlew check jar` | All JUnit tests, registered standalone suites, Spotless, JaCoCo and packaging |
| Manual full-run game | Not executed in this task | Play Campaign through stage transitions; complete/quit Infinite; restart and inspect files; listen for audio regressions |
| Cross-team integration | Not executed in this task | Confirm enemy/Boss event producers, storage contract, ghost renderer and HUD with their owners |

All tests run with Gradle's isolated test home/work directories; no real player profile is used. Verification results are recorded below after the final run.

## Event contract proposal / 事件接口待确认

This is an audit of the code contract, not a record of agreement with another team.

| Item | Current contract |
| --- | --- |
| Event and transport | `EnemyDefeatedEvent` on the synchronous `GameplayEventPublisher` |
| Inputs | Non-blank `runId`, non-blank stable `eventId`, non-null `DefeatedEnemyType` |
| Run lifetime | Same UUID across Campaign stages; new UUID for each new Campaign/Infinite run |
| Trigger | After a real enemy/Boss defeat; shield absorption, damage without death and ending effects are not defeats |
| Redelivery | Reuse the original event ID. `RecordsService.enemyDefeated` accepts it only once per active run |
| Consumer boundary | Screen listeners gate ended/abandoned screens; service rejects wrong-run, closed-run and duplicate events |
| Errors | Invalid event construction throws; publisher logs listener exceptions and continues other listeners |
| Counterpart contact / implementer / confirmation | Pending actual team confirmation; no names or approval invented |

Joint acceptance should cover a normal enemy, special ship, each Boss path and newly added defeat paths; repeat an identical event and deliver a late event after ending. Record the counterpart, commit IDs, date, commands/steps and actual results.

## Storage and rendering handoff

- **KAN-27 (storage owner):** This branch uses the `GhostStore` and `GhostTrack` from PR #17. Files are `ghost-campaign.properties` and `ghost-infinite.properties` alongside the profile. `RunMode` still identifies modes in run history and maps to `GhostTrack.Mode` at the ghost boundary. If the properties file is missing, the service can read a valid binary preview recording within the shared sample limit. New recordings always use properties, and preview files stay on disk.
- **KAN-28 (renderer/HUD owner):** `RecordsService.getGhost(RunMode)` returns an immutable optional track. Use `sampleIndexAt(activeMillis)`, `getPosition(index)`, `scoreAt(activeMillis)`, and `isFinishedAt(activeMillis)` on the current RunSession active clock. Rendering, HUD placement and visual acceptance remain with KAN-28.
- **KAN-25/29/30:** gameplay event additions, style achievements/profile-v2 migration, paging and run-report display remain separate tasks. Preserve the optional mode metadata when evolving the profile format.

Non-author PR review, actual full-run play and counterpart confirmation are required before treating the corresponding tasks as fully accepted.

## Final verification record

Executed on 2026-11-30 (Asia/Seoul), JDK 17, on the implementation based on `3832c37`:

```text
gradlew.bat --offline --no-daemon check jar --console=plain
BUILD SUCCESSFUL
JUnit: 450 discovered, 449 passed, 1 skipped, 0 failed/errors
New ghost tests: 15 recording/storage + 3 screen integration, all passed
Standalone regression suites: 32, all passed
RecordsSmokeTest: 119 checks passed
GameplayIntegrationTest: 35 checks passed
Spotless, JaCoCo report and JAR packaging: passed
git diff --check: passed
```

The skipped case is `JsonLevelWriterTest.rejectsDirectoryAndSymbolicLinkTargets`, an existing environment-dependent symbolic-link test. The first offline full run could not produce coverage because its JaCoCo report dependencies were absent; after downloading them, the complete final offline run above passed. No manual full-game or external joint-integration result is claimed.

## Stale-ghost review follow-up (2026-12-01)

Addressed the stale-best case from [the PR #21 review](https://github.com/clover0409/Invaders-SDP-24592/pull/21#pullrequestreview-6117119262). All four new `GhostBestValidityTest` cases failed against `b021f89` before the fix, reproducing recording-overflow and profile-save/ghost-write-failure scenarios for both modes. After filtering `getGhost(mode)` against the current mode best, all four pass, including restart, intermediate scores, preservation of the old files and recovery with a later valid best.

Full verification: `gradlew.bat --offline --no-daemon check jar --console=plain` passed on JDK 17: 454 JUnit cases discovered, 453 passed, 1 existing symbolic-link case skipped, 0 failures/errors; all 32 standalone suites, Spotless, JaCoCo reporting and JAR packaging passed. `git diff --check` passed.

The KAN-28 HUD/rendering handoff and full-game acceptance remain pending.

## Shared storage repair sync (2026-12-04)

Synchronized `GhostStore`, `GhostTrack`, and the 14-case `GhostStoreTest` exactly
with PR #17 at `09b2ff9`. This brings bounded reads before properties parsing,
empty-track and negative-position rejection, and a failed future for saves queued
after closing the store. Invalid files remain on disk and only disable the ghost.

`RecordsService` now uses `GhostStore.MAX_FILE_BYTES` for its preflight check,
so it accepts the same files as the shared store. The existing empty-file fixture
is written directly because constructing an empty `GhostTrack` is now invalid.
A new service-level regression pads a valid ghost to the exact shared byte limit:
it failed before unifying the limits and passes afterward.

Validation on Windows / JDK 17:

- `gradlew.bat --offline --no-daemon check jar` passed on this branch:
  486 JUnit cases discovered, 485 passed, 1 skipped, 0 failures/errors.
- The same command passed on a clean test merge with main `a7f279d`:
  499 JUnit cases discovered, 498 passed, 1 skipped, 0 failures/errors.
- Both runs passed all 32 standalone suites, Spotless, JaCoCo reporting and JAR
  packaging. The skip is the existing environment-dependent symbolic-link case.
- Test merges with both main and PR #17 at `09b2ff9` were conflict-free.

PR #17 retains its separate profile-backup recovery change and tests. At this sync
point the run-end timing review was still open; the follow-up below addresses it.
KAN-28 visual acceptance remains pending.

## Actual ghost run-end time (2026-12-04)

Addresses the [early END review on PR #17](https://github.com/clover0409/Invaders-SDP-24592/pull/17#issuecomment-7396956780)
in PR #21's recorder and shared storage classes. A run ending at 175 ms with its
last regular sample at 100 ms now keeps the sampled score through 174 ms, and
switches to its final score and END at 175 ms. An end exactly on a sample boundary
also switches at that boundary, including a zero-duration completed run.

- `GhostRecorder` retains `RunRecord.getActiveDurationMillis()`, using the existing
  RunSession clock that excludes pauses and ending effects. The binary preview
  reader also retains the duration already present in its header.
- New callers use `new GhostTrack(mode, runId, finalScore, durationMillis, xs, scores)`.
  The actual duration must include every sample and match the accepted completed
  record. It participates in track equality and read-back verification.
- Properties version 1 gains an optional `duration.ms` field. Exact-duration tracks
  round-trip it; malformed or too-short durations disable the ghost and leave the
  file untouched. This is an additive field, so the filenames and version remain
  compatible with the shared properties format.
- The old five-argument constructor remains available as a deprecated compatibility
  API. Old properties without the field remain readable and retain their previous
  approximate timing, indicated by `hasExactDuration() == false`; an actual end
  cannot be reconstructed from those samples alone. New recordings use exact time.
- Existing KAN-28 calls to `scoreAt` and `isFinishedAt` work unchanged. A temporary
  test merge with PR #28 verifies its actual HUD label before and at 175 ms.

Validation on Windows / JDK 17:

- All six initial timing regressions failed before the fix and passed afterward.
  The complete `GhostEndTimingTest` has 11 passing cases, including both modes
  after restart, binary preview timing, legacy properties, invalid metadata and
  mismatched completion durations.
- `gradlew.bat --offline --no-daemon check jar` passed on the PR branch:
  497 JUnit cases, 496 passed, 1 existing symbolic-link skip, 0 failures/errors.
- The same command passed on the clean main `a7f279d` test merge:
  510 JUnit cases, 509 passed, the same 1 skip, 0 failures/errors.
- Both complete runs passed all 32 standalone suites, Spotless, JaCoCo reporting
  and JAR packaging. `git diff --check` passed.
- The clean PR #28 test merge passed all 13 selected timing/rendering/label cases
  and Spotless. The extra label test exists only in the temporary verification
  checkout; this follow-up does not modify PR #28.

PR #17 was merged into main as `906cc18`, and that main was integrated into this
branch. The two shared-file conflicts in `GhostTrack` and `GhostStore` were
resolved by keeping this branch's exact-duration implementation, including the
earlier storage repairs. PR #17's profile-backup recovery change and its 10-case
`ProfileRecoveryTest` were retained alongside this branch's profile-mode metadata.
The timing issue has one shared implementation; no duplicate fix in #17 is needed.
Full manual gameplay, HUD placement acceptance and profile-v2 integration remain
separate work.

Post-merge verification on this actual branch after integrating main `906cc18`:
`gradlew.bat --offline --no-daemon check jar` passed on Windows / JDK 17 with
520 JUnit cases (516 passed, 4 skipped, 0 failures/errors), all 32 standalone
suites, Spotless, JaCoCo reporting and JAR packaging. The four skips are the
existing symbolic-link case and the three POSIX-permission recovery cases.
