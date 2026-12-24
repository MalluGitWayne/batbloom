# To do

Baseline before this round of work (1.47): the build works, 84 unit tests and 39 device tests pass.

## Problems found, most serious first

Ticked = fixed on the branch `easy-to-use`.

### Can lose what you typed or logged
- [x] Adding a medication: Android's Back throws the whole form away, even from step 3. Opening another tab does too.
- [x] Mock test and question forms close without saving, and without a word, when a number is missing or wrong.
- [x] "Your quit": the quit day changes at once even if you then press Cancel, while everything else needs Save.
- [x] Restoring a backup replaces everything with no way back. A damaged file shows a technical message, and bad settings in it could stop the app from opening.
- [x] No Undo in the app after logging a dose, questions, a slip or a fresh start, or after clearing the exam date.
- [x] A new tag you typed is lost if you press Done instead of Add.
- [x] A mock test result typed wrong can't be corrected or removed.

### Confusing or stuck
- [x] During a session the tab bar is hidden and nothing on screen shows the way out.
- [x] The dose sheet can't scroll: with many doses its buttons are out of reach.
- [x] "Next" in the medication form is greyed out without saying why.
- [x] A Pomodoro cycle ends on one tap during a break, without asking.
- [x] Meds forgets which page was open when you visit another tab, and every tab forgets where you had scrolled to.
- [x] Small wording: "Exam was 1 days ago".

### More steps than needed
- [x] Home's "Start focus" and Exam's "Study now" only open the Focus tab: a second tap is needed to start.
- [x] A dose taken on time needs two taps.
- [x] Adding a medication always goes through three steps; the third is optional extras.
- [x] On small phones the Start button is below the fold.
- [x] Empty Garden, Stats and History pages explain, but have no button.

### Found while testing
- [x] Forms took impossible numbers (999,999 questions in one set, 100,000 cigarettes a day).
- [x] With very large text the dose sheet squeezed names into a few letters a line.

## Needs your decision

- **This repository is public.** It holds no passwords or keys, but its history shows your quit day and course start date (the current code no longer does), and one old commit shows a Gmail address. Making the repository private hides them, but then the app can't check for updates any more. Rewriting the history is possible too, but can't be undone.
- **Weekly backup is off until you pick a folder** (Settings › Backup). Until then nothing is copied off the phone.

## Features that must keep working

Ticked = its screens open and its main actions work after this round (tests and by hand on a test phone). Not tried again by hand: sharing pictures and lists, leave detection with a real other app, Do Not Disturb, launcher shortcuts, and installing an update.

- [x] **Home:** greeting, focus card (live timer while a session runs), medications, smoke-free, FMGE, achievements, garden; order and visibility from Settings; update notice.
- [x] **Focus:** timer 10–120 min, Pomodoro with its plan, stopwatch; subject/tag, own tags; choose a plant; start, give up, stop, breaks, result; clock mode; leave detection and allowed apps; Do Not Disturb; add a forgotten session.
- [x] **Garden:** plants with All/Today/This week; remove or clear wilted; count a cut-off session. **Stats:** week, streak, chart, insights, tags. **Awards:** score, almost there, groups, details, share.
- [x] **Exam:** date and countdown, daily goal, questions with +10/+25/+50, sets with accuracy, week chart, subjects and pace, mock tests with trend and weakest subjects, daily reminder.
- [x] **Quit:** quit day and time, smoke-free clock, milestones, savings and treat, breathing, cravings, slips, reason, tips.
- [x] **Meds:** add, edit, archive, delete; daily, weekdays, every few days, changing doses, as needed; log, skip, change, late and yesterday's doses; supply; month view; history, filter and share; PDF list; reminders, round-up, snooze, test reminder.
- [x] **Varenicline course:** on/off, start, times, plan, tablets, dose log, missed-dose advice.
- [x] **Settings:** appearance, focus, tabs, Home, permissions, backup (weekly, file, share, restore), updates.
- [x] **Outside the app:** four widgets, quick-settings tile, launcher shortcuts, session, dose, milestone, study and weekly notifications.

## Ideas for later (not planned)

- Remind once a month to make a backup when the weekly one is off.
- Landscape layout for tablets.
