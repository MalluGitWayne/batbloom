# To do

Baseline before this round of work (1.47): the build works, 84 unit tests and 39 device tests pass.

## Problems found, most serious first

### Can lose what you typed or logged
- [ ] Adding a medication: Android's Back throws the whole form away, even from step 3. Opening another tab does too.
- [ ] Mock test and question forms close without saving, and without a word, when a number is missing or wrong.
- [ ] "Your quit": the quit day changes at once even if you then press Cancel, while everything else needs Save.
- [ ] Restoring a backup replaces everything with no way back. A damaged file shows a technical message, and bad settings in it could stop the app from opening.
- [ ] No Undo in the app after logging a dose, questions, a slip or a fresh start, or after clearing the exam date.
- [ ] A new tag you typed is lost if you press Done instead of Add.
- [ ] A mock test result typed wrong can't be corrected or removed.

### Confusing or stuck
- [ ] During a session the tab bar is hidden and nothing on screen shows the way out.
- [ ] The dose sheet can't scroll: with many doses its buttons are out of reach.
- [ ] "Next" in the medication form is greyed out without saying why.
- [ ] A Pomodoro cycle ends on one tap during a break, without asking.
- [ ] Meds forgets which page was open when you visit another tab, and every tab forgets where you had scrolled to.
- [ ] Small wording: "Exam was 1 days ago".

### More steps than needed
- [ ] Home's "Start focus" and Exam's "Study now" only open the Focus tab: a second tap is needed to start.
- [ ] A dose taken on time needs two taps.
- [ ] Adding a medication always goes through three steps; the third is optional extras.
- [ ] On small phones the Start button is below the fold.
- [ ] Empty Garden, Stats and History pages explain, but have no button.

## Features that must keep working

- [ ] **Home:** greeting, focus card (live timer while a session runs), medications, smoke-free, FMGE, achievements, garden; order and visibility from Settings; update notice.
- [ ] **Focus:** timer 10–120 min, Pomodoro with its plan, stopwatch; subject/tag, own tags; choose a plant; start, give up, stop, breaks, result; clock mode; leave detection and allowed apps; Do Not Disturb; add a forgotten session.
- [ ] **Garden:** plants with All/Today/This week; remove or clear wilted; count a cut-off session. **Stats:** week, streak, chart, insights, tags. **Awards:** score, almost there, groups, details, share.
- [ ] **Exam:** date and countdown, daily goal, questions with +10/+25/+50, sets with accuracy, week chart, subjects and pace, mock tests with trend and weakest subjects, daily reminder.
- [ ] **Quit:** quit day and time, smoke-free clock, milestones, savings and treat, breathing, cravings, slips, reason, tips.
- [ ] **Meds:** add, edit, archive, delete; daily, weekdays, every few days, changing doses, as needed; log, skip, change, late and yesterday's doses; supply; month view; history, filter and share; PDF list; reminders, round-up, snooze, test reminder.
- [ ] **Varenicline course:** on/off, start, times, plan, tablets, dose log, missed-dose advice.
- [ ] **Settings:** appearance, focus, tabs, Home, permissions, backup (weekly, file, share, restore), updates.
- [ ] **Outside the app:** four widgets, quick-settings tile, launcher shortcuts, session, dose, milestone, study and weekly notifications.

## Ideas for later (not planned)

- Remind once a month to make a backup when the weekly one is off.
- Landscape layout for tablets.
