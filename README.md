# Batbloom

A night-garden focus timer for Android. Start a session and a plant grows under the moon. Leave for a distracting app and it wilts.

- **Focus sessions** of 10–120 min, **Pomodoro** cycles (focus rounds with short and long breaks that start on their own), or a **stopwatch** that counts up until you stop it (at least 10 min to count).
- **Leave detection.** With Usage access on, opening an app that isn't on your allow list gives you 10 seconds to come back. After that the plant wilts. The home screen, phone calls and the lock screen are always allowed.
- **Garden** of every session with **Stats** beside it (one tab): today, this week, streak, success rate and minutes per tag. A session you forgot to time can be added by hand, and one cut off by a restart can be counted.
- **Exam tab** for FMGE: an exam countdown, a daily study goal, minutes per subject (subjects not started yet are listed) with the pace needed to start them all in time, a study streak, an MCQ question counter and mock test scores. A **daily FMGE reminder** at a time you choose suggests the subjects to study.
- **Backup:** automatic weekly backup to a folder you choose (keeps the last 4, and tells you if one fails), plus manual save and restore. **Background** settings help keep reminders on time on phones with aggressive battery savers.
- **Meds tab** for the medications you take: daily, specific days, every few days, doses that change over time, or as needed. Reminders have Taken / Skip / Snooze buttons (a tap there or on a widget can be undone) and repeat every 30 minutes for up to 3 hours; a 9 PM round-up lists anything not logged. Stock counts with a low-stock warning, a history you can share as a spreadsheet, and a medication list as a PDF.
- **Varenicline course** (Meds tab › ⋮ › Varenicline course). Off until you switch it on; it starts as the usual 12-week plan, 0.5 mg in the morning on Days 1–3, 0.5 mg twice a day on Days 4–7, then 1 mg twice a day to Day 84. The start date, times and doses are editable.
  - Dose reminders use exact alarms that are set again after a reboot (a dose that came due while the phone was off is reminded about when it starts again). Each one has Taken / Skip / Snooze buttons and the right mg for that day.
  - A dose log, missed-dose advice (skip it if the next dose is close, never take two at once) and tablet stock with a warning about 4 days before it runs out.
- **Quit tab**, smoke-free:
  - **Health milestones** front and centre: a live smoke-free clock, the date and time of every milestone, a progress ring and countdown to the next one, a timeline of all nine, and a notification the moment each is reached. The next one also shows on the Focus screen and widget.
  - A smoke-free tracker: time, cigarettes not smoked, money saved and life regained.
  - **Craving? Breathe:** a short breathing exercise, and a log of cravings and what set them off.
  - Badges for quit milestones. Finishing the course unlocks the Dawnbreath Lily.
  - It's a tracker and **does not replace medical advice**.
- **Garden:** clear wilted plants all at once, or long-press one to remove it.
- **Seven original night plants** unlock as you bloom (5, 15, 30, 60 and 100 finished sessions); the Dawnbreath Lily comes with finishing the quit course.
- **Widgets:** the bloom widget paints the night sky with today's plant and your recent plants (centred and larger when you make it tall), its Focus button names the mode it starts, and a **dose button** appears around your dose times to mark it taken in one tap. Two Hevy-style calendars show your consistency: a **study calendar** (days you studied, shaded by your goal) and a **smoke-free calendar** (every clean day since the quit day, slips ringed in red). Both lay out like a workout-history widget: this month, compact, and centred at any size. A **meds widget** shows the next dose and today's count, and logs it in one tap.
- **Weekly summary** on Sunday evening: your focus, doses and cravings against last week. **Do Not Disturb** can come on during sessions.
- **Themes:** Dark, OLED black, Light, or follow the system. No ads, no accounts. Everything is stored on the phone with Room. The internet is used only to check GitHub for updates.

## Updates

Settings › Updates checks this repo's latest GitHub release, downloads its APK, checks that it's signed with Batbloom's key and installs it.

To publish a new version, bump `versionCode` and `versionName` in `app/build.gradle.kts`, then run:

```
./release.sh "What changed"
```

This builds the signed release (tests run first) and creates the GitHub release with the APK.

The signing key lives outside the repo in `~/.batbloom/` and `~/.gradle/gradle.properties`. Keep a backup: without it, updates can't be installed over the existing app.

## Build

```
gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
gradlew testDebugUnitTest    # rule and stats tests
gradlew lintDebug            # Android lint
```

Kotlin and Jetpack Compose, minSdk 26, AGP 9.2, Room through KSP.
