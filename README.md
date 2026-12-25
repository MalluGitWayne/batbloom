# Batbloom

A night-garden focus timer for Android. Start a session and a plant grows under the moon. Leave for a distracting app and it wilts.

- **Focus sessions** of 10–120 min, **Pomodoro** cycles (focus rounds with short and long breaks that start on their own), or a **stopwatch** that counts up until you stop it (at least 10 min to count).
- **Leave detection.** With Usage access on, opening an app that isn't on your allow list gives you 10 seconds to come back. After that the plant wilts. The home screen, phone calls and the lock screen are always allowed.
- **Garden** of every session, with **Stats** (this week, streak, success rate and minutes per tag) and **Awards** beside it. It opens from Home or the Focus menu. A session you forgot to time can be added by hand, and one cut off by a restart can be counted.
- **Exam tab** for FMGE: an exam countdown, a daily study goal, minutes per subject (subjects not started yet are listed) with the pace needed to start them all in time, a study streak, an MCQ question counter and mock test scores. A **daily FMGE reminder** at a time you choose suggests the subjects to study.
- **Backup:** automatic weekly backup to a folder you choose (keeps the last 4, and tells you if one fails), plus manual save and restore. Settings › Permissions helps keep reminders on time on phones with aggressive battery savers.
- **Meds tab** for the medications you take: daily, specific days, every few days, doses that change over time, or as needed. Reminders have Taken / Skip / Snooze buttons (a tap there or on a widget can be undone) and repeat every 30 minutes for up to 3 hours; a 9 PM round-up lists anything not logged. Stock counts with a low-stock warning, a history you can share as a spreadsheet, and a medication list as a PDF.
- **Varenicline course** (Meds tab › menu › Varenicline course). Off until you switch it on; it starts as the usual 12-week plan, 0.5 mg in the morning on Days 1–3, 0.5 mg twice a day on Days 4–7, then 1 mg twice a day to Day 84. The start date, times and doses are editable.
  - Dose reminders use exact alarms that are set again after a reboot (a dose that came due while the phone was off is reminded about when it starts again). Each one has Taken / Skip / Snooze buttons and the right mg for that day.
  - A dose log, missed-dose advice (skip it if the next dose is close, never take two at once) and tablet stock with a warning about 4 days before it runs out.
- **Quit tab**, smoke-free:
  - A live smoke-free clock with the next **health milestone** and its countdown, a page with the date of all nine, and a notification the moment each is reached. The next one also shows on the widget.
  - A smoke-free tracker: time, cigarettes not smoked, money saved and life regained.
  - **Craving? Breathe:** a short breathing exercise, and a log of cravings and what set them off.
  - Badges for quit milestones. Finishing the course unlocks the Dawnbreath Lily.
  - It's a tracker and **does not replace medical advice**.
- **Garden:** clear wilted plants all at once from the menu, or tap one to remove it.
- **Seven original night plants** unlock as you bloom (5, 15, 30, 60 and 100 finished sessions); the Dawnbreath Lily comes with finishing the quit course.
- **Widgets:** the bloom widget paints the night sky with today's plant and your recent plants (centred and larger when you make it tall), its Focus button names the mode it starts, and a **dose button** appears around your dose times to mark it taken in one tap. Two Hevy-style calendars show your consistency: a **study calendar** (solid when you met your goal, lighter when you studied less) and a **smoke-free calendar** (every clean day since the quit day, slips ringed in red). Both lay out like a workout-history widget: this month, compact, and centred at any size. A **meds widget** shows the next dose and today's count, and logs it in one tap.
- **Weekly summary** on Sunday evening: your focus, doses and cravings against last week. **Do Not Disturb** can come on during sessions.
- **Themes:** Dark, OLED black, Light, or follow the system. No ads, no accounts. Everything is stored on the phone with Room. The internet is used only to check GitHub for updates.

## Using it

- **Start focus** on Home starts at once with what's written under the button; tap that line to change it. Within the first 15 seconds **Cancel** stops the session without a wilted plant.
- Around a dose's time, **Take** logs it in one tap. Earlier or later, **Log** lets you set the time.
- Most things you log or change can be taken back with **Undo** at the bottom of the screen.

## Backup and restore

Everything is stored only on the phone. Uninstalling the app or losing the phone loses it, unless you have a backup.

- **Automatic:** Settings › Backup › Weekly backup, then pick a folder. The last 4 copies are kept. The folder is on the phone, so also share a copy to Google Drive now and then.
- **By hand:** Settings › Backup › Save to a file, or Share and pick Drive.
- **Restore:** Settings › Backup › Restore from a file, pick the `batbloom-….json` file, then Replace and restart. This replaces everything in the app.
- **Restored the wrong one?** Settings › Backup › Undo the last restore.

The backup file isn't encrypted and includes your medications: keep it somewhere private.

## Run it

You need the Android SDK and Java 21 (Android Studio has both).

```
gradlew installDebug              # builds it and installs it on a connected phone or emulator
gradlew assembleDebug             # only builds: app/build/outputs/apk/debug/app-debug.apk
gradlew testDebugUnitTest         # rule and stats tests
gradlew lintDebug                 # Android lint
gradlew connectedDebugAndroidTest # screen and data tests, on an emulator only: they wipe the app's data
```

Don't put a debug build on the phone you use every day: it's signed differently, so Android asks you to uninstall the real app first, which deletes its data.

Kotlin and Jetpack Compose, minSdk 26, AGP 9.2, Room through KSP. GitHub runs the same checks on every push.

## Publish a new version

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts`, and merge and push everything to `main`.
2. Start an emulator and run `EMULATOR=emulator-5554 ./release.sh "What changed"` in Git Bash (`SKIP_UI_TESTS=1` instead publishes without the screen tests).

It stops, with the reason, when something isn't pushed, the version isn't new or the signing key is missing. Otherwise it runs the tests, builds the signed app and creates the GitHub release. On the phone, Settings › Updates then offers it: it downloads the APK, checks that it's signed with Batbloom's key and installs it.

The signing key lives outside the repo in `~/.batbloom/` and `~/.gradle/gradle.properties`. Keep a copy of both somewhere safe: without them, updates can't be installed over the existing app.

## Common problems

| Problem | What to do |
| --- | --- |
| Reminders come late or not at all | Settings › Permissions: allow notifications and running in the background. Some phones need one more step, which is shown there. |
| Plants don't wilt when you leave | Turn on leave detection (Settings › Permissions › Usage access). |
| The weekly backup failed | Settings › Backup › Folder: choose the folder again. |
| "This backup file is damaged" | Nothing was changed. Restore an older copy. |
| "App not installed" | The APK is signed with another key, such as a debug build. Uninstalling Batbloom deletes all its data: save a backup outside the app first (Settings › Backup › Share), then uninstall. |
| `SDK location not found` when building | Set `ANDROID_HOME` to the SDK folder, or open the project once in Android Studio. |
