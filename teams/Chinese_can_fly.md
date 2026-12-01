# Chinese can fly

**Project:** 3. Records & Achievements System

**Course:** CSE2024 · Section 24592 · 2026 Semester 2

**Git workflow:** [Team Git workflow](../docs/Git_Workflow.md)

## 1. Team Introduction

We are a seven-member team developing a records and achievements system for Space Invaders. Our goal is to help players review performance, track progress, and unlock achievements.

| Member | GitHub | Responsibility |
| --- | --- | --- |
| Chen Huiqing | [clover0409](https://github.com/clover0409) | Team coordination, cross-team communication, and PR reviews. |
| Wei Junjie | [arjen12138](https://github.com/arjen12138) | Game-result capture and records data model. |
| Tan Zhaokun | [wrxtzk](https://github.com/wrxtzk) | Local saving, loading, and data recovery. |
| Sun Chendi | [sunchendi](https://github.com/sunchendi) | Personal bests and top-ten rankings. |
| He Hanjun | [Godovo666](https://github.com/Godovo666) | Achievement conditions and unlock logic. |
| Xu Linhao | [woshi777](https://github.com/woshi777) | Records screen and achievement notifications. |
| Yang Tianshi | [MiooYoung](https://github.com/MiooYoung) | Gameplay event integration and regression testing. |

## 2. Team Requirements

Record completed games, maintain personal bests and rankings, save progress locally, and display achievements. The extension adds a ghost of the player's best run, style achievements, and a per-stage run report built on the same records data. The system supports one local single-player profile; online rankings, two-player records, and currency/item rewards are outside its scope.

## 3. Detailed Requirements

The following are sub-requirements of **Project 3: Records & Achievements System**.

| ID | Requirement |
| --- | --- |
| 3.1 | Save one record per completed run: unique run ID, score, enemies defeated, active play duration excluding pauses, and completion time. Ignore duplicate completion events. |
| 3.2 | Track the highest score, most enemies defeated in one run, and longest survival time. Update only when a value exceeds the previous best. |
| 3.3 | Show up to ten completed runs by descending score. Break ties by earlier completion time, then run ID. Show an empty state when no records exist. |
| 3.4 | Save records and unlocked achievements locally and restore them after restart. Preserve invalid save files for recovery, report load/write failures, and avoid overwriting valid data on failure. |
| 3.5 | Implement five achievements: complete a first run, defeat a first enemy, defeat 20 enemies in one run, survive 60 active seconds in one run, and beat a previous run’s high score. Unlock each once per profile. |
| 3.6 | Show achievement names, conditions, status, and unlock times. Queue new-unlock notifications without blocking gameplay, and list newly unlocked achievements in the game-over summary. |
| 3.7 | Build our records and achievements screen showing personal bests, rankings, and achievement status, with open/close hooks for integration. |
| 3.8 | Ghost run: sample the player ship's horizontal position and score every 100 ms of active play. When a completed run sets a new high score for its mode (Campaign or Infinite), save it as that mode's ghost. In later runs, draw the ghost as a non-interactive translucent ship and show the live score difference. A missing or invalid ghost file disables the ghost without affecting play or records. |
| 3.9 | Add five style achievements: Sharpshooter (at least 80% accuracy with at least 20 shots in one cleared Campaign stage), Untouchable (clear a Campaign stage without losing a life), UFO Hunter (defeat the special ship), Long Haul (survive 120 active seconds in Infinite Mode), and the hidden Stage Pioneer (clear a Campaign stage for the first time), shown as "???" until unlocked. Page the achievements screen, and preserve achievement IDs unknown to the running version instead of treating the profile as invalid. |
| 3.10 | After each run, show per-stage active time, accuracy, and enemies defeated, with comparisons against personal bests. Store the per-stage breakdown with the run record through a versioned profile migration that keeps existing records readable. |
| 3.11 | Survival Champion: unlock once per local profile on the first successful 60-Second Survival challenge clear. Death, including a fatal collision in the final active frame, or leaving with Escape does not qualify. Save and restore its unlock time, and show the new unlock on the challenge result screen. Challenge scores do not enter regular run records, personal bests, rankings or currency rewards. Tracked by [KAN-31](https://mioyoung0428.atlassian.net/browse/KAN-31). |
| 3.12 | Completionist: unlock once per local profile after the five original achievements in 3.5 and Survival Champion in 3.11 are earned. Show Progress: X/6 and preserve the unlock date at 6/6. These six prerequisites are fixed; style achievements in 3.9, hidden titles and future additions do not change them. Unlock through either regular-run or challenge completion. Backfill eligible older profiles using the latest of the six prerequisite unlock times without replaying old notifications or changing existing progress. Tracked by [KAN-31](https://mioyoung0428.atlassian.net/browse/KAN-31). |

Design notes and acceptance details for 3.8–3.10 are in [Records extension design notes](../docs/records-extension-design.md). Achievement thresholds will be checked against game difficulty. Each feature owner will test their module; integration checks will cover persistence, ranking ties, duplicate events, achievement thresholds, and navigation.

## 4. Dependencies on Other Teams

These are specific integration requests needed by our sub-requirements. Our team remains responsible only for the Records & Achievements System.

| Our sub-requirement | Support needed from other teams |
| --- | --- |
| 3.7: Open the records screen | The team responsible for menu navigation connects a menu action to our screen’s open hook and handles return navigation. |
| 3.6 and 3.8: Display unlock notifications and the ghost score difference | The team responsible for the gameplay interface provides a display hook or reserved area; our system supplies achievement notification and score-difference content. |
| 3.1, 3.5, and 3.9: Count enemy defeats and stage clears | The teams modifying enemy behavior and level progression expose consistent defeat events (including whether the special ship was defeated) and stage-clear events, allowing our system to count each fact once and evaluate achievements. |
