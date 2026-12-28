package com.malluwayne.batbloom

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onLast
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Opens every tab and the main sheets in the real app, so a crash or a missing screen is caught before release.
 * Runs on a device or emulator: ./gradlew connectedDebugAndroidTest
 */
class ScreensTest {
    @get:Rule(order = 0) val notifications: androidx.test.rule.GrantPermissionRule =
        androidx.test.rule.GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Before fun setUp() {
        // These tests end any running session and change settings: on a real phone that would wilt a real plant and
        // hide celebrations not yet shown. They only run on an emulator, unless asked for with
        // -Pandroid.testInstrumentationRunnerArguments.allowDevice=true.
        val allowDevice = androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("allowDevice") == "true"
        org.junit.Assume.assumeTrue("Not an emulator: skipped so the phone's data isn't changed", allowDevice || isEmulator())
        // A session left running on the device (the app now picks one up again when reopened) would change every
        // screen these tests look at: end it first.
        val engine = com.malluwayne.batbloom.focus.FocusEngine
        com.malluwayne.batbloom.focus.LiveSessions.clear(BatbloomApp.instance)
        if (engine.isActive) {
            engine.giveUp(BatbloomApp.instance)
            rule.waitUntil(10_000) { !engine.isActive }
        }
        rule.runOnUiThread { engine.dismiss(); com.malluwayne.batbloom.ui.Notice.current.value = null }
        val p = BatbloomApp.instance.prefs
        rule.runOnUiThread {
            p.setSmokingSetupDone()
            p.setExamTab(true); p.setQuitTab(true); p.setMedsTab(true)
            p.markBadgesSeen(com.malluwayne.batbloom.quit.Badges.all.map { it.id })
            Nav.tab.value = 6
        }
        rule.waitForIdle()
    }

    private fun isEmulator(): Boolean {
        val b = listOf(android.os.Build.FINGERPRINT, android.os.Build.HARDWARE, android.os.Build.PRODUCT).joinToString(" ").lowercase()
        return listOf("generic", "emulator", "goldfish", "ranchu", "sdk_gphone", "sdk_google").any { it in b }
    }

    private fun tab(label: String) {
        rule.onAllNodesWithText(label).onFirst().performClick()
        rule.waitForIdle()
    }

    @Test fun homeShowsCards() {
        rule.onNodeWithText("FMGE").assertExists()
        rule.onNodeWithText("Garden").assertExists()
        rule.onNodeWithText("Start focus").assertIsDisplayed()
    }

    @Test fun everyTabOpens() {
        tab("Focus"); rule.onNodeWithText("Start").assertIsDisplayed() // always in reach, also on a small phone
        tab("Exam"); rule.onNodeWithText("FMGE preparation").assertIsDisplayed()
        tab("Quit"); rule.onAllNodesWithText("Quit").onFirst().assertIsDisplayed()
        tab("Meds"); rule.onNodeWithText("Medications").assertIsDisplayed()
        // Settings opens from the gear on Home (five tabs in the bar).
        tab("Home"); rule.onNodeWithContentDescription("Settings").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Tabs").assertIsDisplayed()
    }

    @Test fun gardenAndAwardsOpenFromHome() {
        rule.onNodeWithText("Garden").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Awards").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Score").assertIsDisplayed()
    }

    /** Left open over midnight, every page moves on to the new day without being touched. */
    @Test fun openPagesFollowTheDate() {
        val p = BatbloomApp.instance.prefs
        val was = p.examDate.value
        val zone = java.time.ZoneId.systemDefault()
        val today = java.time.LocalDate.now()
        fun set(days: Long) = rule.runOnUiThread { Today.refresh(java.time.Clock.fixed(today.plusDays(days).atTime(12, 0).atZone(zone).toInstant(), zone)) }
        rule.runOnUiThread { p.setExamDate(today.plusDays(10)); Nav.tab.value = 5 }
        rule.waitForIdle()
        try {
            rule.onNodeWithText("days to FMGE").assertExists(); rule.onNodeWithText("10").assertExists()
            set(1); rule.waitForIdle()
            rule.onNodeWithText("9").assertExists()
            set(0); rule.waitForIdle(); rule.onNodeWithText("10").assertExists()
        } finally {
            rule.runOnUiThread { p.setExamDate(was); Today.refresh() }
        }
    }

    /** Android's install question can go away unanswered (Home, a call): the page must not stay on "Installing". */
    @Test fun anUnansweredInstallCanBeTriedAgain() {
        val update = com.malluwayne.batbloom.update.SelfUpdate
        rule.runOnUiThread { Nav.tab.value = 4 }
        rule.waitForIdle()
        rule.onNodeWithText("Updates").performScrollTo().performClick(); rule.waitForIdle()
        try {
            rule.runOnUiThread { update.state = com.malluwayne.batbloom.update.SelfUpdate.State.Installing }
            rule.waitForIdle()
            rule.onNodeWithText("Try again").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Try again").assertDoesNotExist()
            org.junit.Assert.assertEquals(com.malluwayne.batbloom.update.SelfUpdate.State.Idle, update.state)
        } finally {
            rule.runOnUiThread { update.state = com.malluwayne.batbloom.update.SelfUpdate.State.Idle }
        }
    }

    /** Data from a version that didn't save the dates: they're asked for, and stay empty with "Not now". */
    @Test fun missingDatesAreAskedFor() {
        val app = BatbloomApp.instance
        val sp = app.getSharedPreferences("batbloom", android.content.Context.MODE_PRIVATE)
        val was = app.prefs.quitDate.value
        sp.edit().putString("ask_dates", "course,quit").commit()
        val asking = com.malluwayne.batbloom.data.Prefs(app)
        org.junit.Assert.assertEquals(2, asking.askDates.value.size)
        fun swap(p: com.malluwayne.batbloom.data.Prefs) = BatbloomApp::class.java.getDeclaredField("prefs").apply { isAccessible = true }.set(app, p)
        val own = app.prefs
        try {
            rule.runOnUiThread { swap(asking) }
            rule.activityRule.scenario.recreate(); rule.waitForIdle()
            rule.onNodeWithText("Two dates are missing").assertIsDisplayed()
            rule.onNodeWithText("Set your quit day").performClick(); rule.waitForIdle()
            rule.onNodeWithText("OK").performClick(); rule.waitForIdle()
            rule.onNodeWithText("A date is missing").assertIsDisplayed()
            org.junit.Assert.assertEquals(java.time.LocalDate.now(), asking.quitDate.value)
            rule.onNodeWithText("Not now").performClick(); rule.waitForIdle()
            rule.onNodeWithText("A date is missing").assertDoesNotExist()
            org.junit.Assert.assertTrue(!sp.contains("ask_dates"))
        } finally {
            rule.runOnUiThread { swap(own); own.setQuitDate(was); own.datesAsked() }
        }
    }

    /** Choosing what a forgotten session was for must not change what the next one is for. */
    @Test fun addingAPastSessionLeavesTheNextOneAlone() {
        val p = BatbloomApp.instance.prefs
        val was = p.tag.value
        rule.runOnUiThread { p.setTag("Study"); Nav.garden.value = 0; Nav.tab.value = 1 }
        rule.waitForIdle()
        try {
            rule.onNodeWithContentDescription("More").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Add a session").performClick(); rule.waitForIdle()
            rule.onAllNodesWithText("Study").onLast().performClick(); rule.waitForIdle()
            rule.onAllNodesWithText("Reading").onLast().performClick(); rule.waitForIdle()
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Focusing on").fetchSemanticsNodes().isEmpty() }
            rule.onAllNodesWithText("Reading").onLast().assertIsDisplayed() // the form has it
            org.junit.Assert.assertEquals("Study", p.tag.value)
        } finally {
            rule.runOnUiThread { p.setTag(was) }
        }
    }

    /** Too early, Stop on a stopwatch wilts the plant: it asks first, on the screen and in the notification. */
    @Test fun stoppingAStopwatchTooEarlyAsksFirst() {
        val engine = com.malluwayne.batbloom.focus.FocusEngine
        val ctx = BatbloomApp.instance
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java)
        fun note(title: String) = nm.activeNotifications.map { it.notification }.firstOrNull { title in "${it.extras.getCharSequence("android.title")}" }
        fun tap(title: String, button: String) {
            rule.waitUntil(10_000) { note(title)?.actions?.any { it.title == button } == true }
            note(title)!!.actions.first { it.title == button }.actionIntent.send()
        }
        fun running() = engine.state.value is com.malluwayne.batbloom.focus.FocusEngine.State.Running
        rule.runOnUiThread { engine.start(ctx, com.malluwayne.batbloom.focus.FocusEngine.Request(25, "Study", null, "moonflower", stopwatch = true)); Nav.tab.value = 0 }
        rule.waitUntil(10_000) { (engine.state.value as? com.malluwayne.batbloom.focus.FocusEngine.State.Running)?.let { it.sessionId >= 0 } == true }
        try {
            // On the screen: asked, and Keep going keeps it.
            rule.onNodeWithText("Stop (needs 10 min)").performClick()
            rule.onNodeWithText("Stop before 10 minutes?").assertIsDisplayed()
            rule.onNodeWithText("Keep going").performClick()
            org.junit.Assert.assertTrue(running())
            // In the notification: the same.
            tap("Growing your", "Stop"); tap("Stop before 10 minutes?", "Keep going")
            rule.waitUntil(10_000) { note("Growing your") != null }
            org.junit.Assert.assertTrue(running())
            tap("Growing your", "Stop"); tap("Stop before 10 minutes?", "Yes, stop")
            rule.waitUntil(10_000) { !running() }
        } finally {
            if (engine.isActive) engine.giveUp(ctx)
            rule.waitUntil(10_000) { !engine.isActive }
            rule.runOnUiThread { engine.dismiss() }
        }
    }

    /** Every line of Settings opens its page, and Back returns to the list and then to Home. */
    @Test fun settingsPagesOpenAndClose() {
        tab("Home"); rule.onNodeWithContentDescription("Settings").performClick(); rule.waitForIdle()
        for ((line, inside) in listOf(
            "Appearance" to "OLED black", "Focus" to "Allowed apps", "Tabs" to "Smoke-free timer, savings and milestones", "Home" to "Achievements",
            "Permissions" to "Usage access", "Backup" to "Weekly backup", "Updates" to "Check for updates",
        )) {
            // "Home" and "Focus" are also tabs (and the way back): the line is the one with an arrow, inside the list.
            rule.onAllNodes(hasText(line) and hasClickAction() and hasAnyAncestor(hasScrollAction())).onLast()
                .performScrollTo().performClick(); rule.waitForIdle()
            rule.onNodeWithText(inside).assertExists()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
            rule.onNodeWithText("Appearance").assertExists()
        }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.onNodeWithText("Start focus").assertIsDisplayed()
    }

    /** Reminders and the course moved from dialogs and folded cards to their own pages. */
    @Test fun medsMenuPagesOpen() {
        tab("Meds")
        for ((item, inside) in listOf("History" to "Share", "Reminders" to "Evening round-up", "Varenicline course" to "Track this course")) {
            rule.onNodeWithContentDescription("More").performClick(); rule.waitForIdle()
            rule.onNodeWithText(item).performClick(); rule.waitForIdle()
            rule.onNodeWithText(inside).assertExists()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
            rule.onNodeWithContentDescription("Add a medication").assertExists()
        }
    }

    /** Subjects and mock tests have their own pages, and both ways back work. */
    @Test fun examPagesOpenAndClose() {
        tab("Exam")
        rule.onNodeWithText("Subjects").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Pathology").assertExists()
        rule.onNodeWithText("FMGE preparation").assertDoesNotExist()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.onNodeWithText("FMGE preparation").assertExists()
        rule.onNodeWithText("Mock tests").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Add a result").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Add a test result").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.onAllNodesWithText("Exam").onFirst().performClick(); rule.waitForIdle()
        rule.onNodeWithText("FMGE preparation").assertExists()
    }

    /** Milestones and savings open from the Quit tab. */
    @Test fun quitPagesOpen() {
        val p = BatbloomApp.instance.prefs
        val before = p.quitDate.value
        rule.runOnUiThread { p.setQuitDate(java.time.LocalDate.now().minusDays(20)) }
        try {
            tab("Quit")
            rule.onNodeWithText("Health milestones").performScrollTo().performClick(); rule.waitForIdle()
            rule.onNodeWithText("1 month").assertExists()
            rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
            rule.onNodeWithText("Savings").performScrollTo().performClick(); rule.waitForIdle()
            rule.onNodeWithText("Cigarettes not smoked").assertExists()
        } finally { rule.runOnUiThread { p.setQuitDate(before) } }
    }

    @Test fun examQuestionCounterAdds() {
        tab("Exam")
        val before = com.malluwayne.batbloom.stats.ExamPlan.parseMcq(BatbloomApp.instance.prefs.mcq.value)[java.time.LocalDate.now()] ?: 0
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("+10"))
        rule.onNodeWithText("+10").performClick(); rule.waitForIdle()
        val after = com.malluwayne.batbloom.stats.ExamPlan.parseMcq(BatbloomApp.instance.prefs.mcq.value)[java.time.LocalDate.now()] ?: 0
        // JUnit, not Kotlin's assert(): Android runs tests with JVM assertions off, so assert() never checks anything.
        org.junit.Assert.assertEquals(before + 10, after)
        rule.runOnUiThread {
            val p = BatbloomApp.instance.prefs
            val m = com.malluwayne.batbloom.stats.ExamPlan.parseMcq(p.mcq.value).toMutableMap()
            m[java.time.LocalDate.now()] = before
            p.setMcq(com.malluwayne.batbloom.stats.ExamPlan.formatMcq(m, java.time.LocalDate.now())); p.addMcqTotal(-10)
        }
    }

    /** One tap on Home starts the session; cancelled within seconds it leaves nothing behind. */
    @Test fun startFromHomeAndCancel() {
        val engine = com.malluwayne.batbloom.focus.FocusEngine
        val before = kotlinx.coroutines.runBlocking { BatbloomApp.instance.repo.sessionsNow().size }
        rule.onNodeWithText("Start focus").performClick()
        rule.waitUntil(10_000) { (engine.state.value as? com.malluwayne.batbloom.focus.FocusEngine.State.Running)?.let { it.sessionId >= 0 } == true }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Cancel").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Cancel").performClick()
        rule.waitUntil(10_000) { !engine.isActive }
        rule.waitUntil(5_000) { kotlinx.coroutines.runBlocking { BatbloomApp.instance.repo.sessionsNow().size } == before }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Start").fetchSemanticsNodes().isNotEmpty() }
    }

    /** What's typed stays: Back goes one step back, and another tab doesn't throw the form away. */
    @Test fun medicationFormKeepsWhatYouTyped() {
        tab("Meds")
        rule.onNodeWithContentDescription("Add a medication").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Next").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Enter the name").assertExists()
        rule.onNodeWithText("Name").performTextInput("Zzz test"); rule.waitForIdle()
        rule.onNodeWithText("Next").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Set a schedule").assertExists()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle()
        rule.onNodeWithText("Zzz test").assertExists()
        tab("Home"); tab("Meds")
        rule.onNodeWithText("Zzz test").assertExists()
        // Tapping the tab again goes to its first page, which offers to go on.
        tab("Meds")
        rule.onNodeWithText("Continue adding Zzz test").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Discard").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Medications").assertIsDisplayed()
        rule.onNodeWithText("Continue adding Zzz test").assertDoesNotExist()
    }

    /** A form with something missing says so and stays open, instead of closing without saving. */
    @Test fun testResultFormExplainsAndUndoes() {
        val p = BatbloomApp.instance.prefs
        val before = p.mockTests.value
        try {
            tab("Exam")
            rule.onNodeWithText("Mock tests").performScrollTo().performClick(); rule.waitForIdle()
            rule.onNodeWithText("Add a result").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
            rule.onNodeWithText("Enter your score").assertExists()
            rule.onNodeWithText("Score").performTextInput("190"); rule.waitForIdle()
            rule.onNodeWithText("Save").performClick(); rule.waitForIdle()
            rule.waitUntil(5_000) { p.mockTests.value != before }
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Undo").performClick()
            rule.waitUntil(5_000) { p.mockTests.value == before }
        } finally { rule.runOnUiThread { p.setMockTests(before) } }
    }

    /** A dose due now: one tap logs it, Undo takes it back. */
    @Test fun doseIsTakenInOneTapAndUndone() = kotlinx.coroutines.runBlocking {
        val app = BatbloomApp.instance
        val at = java.time.LocalTime.now().withSecond(0).withNano(0)
        val id = com.malluwayne.batbloom.meds.Meds.save(app, com.malluwayne.batbloom.data.MedEntity(name = "Zzz pill", form = "Tablet", times = "$at*1", startDate = java.time.LocalDate.now().toString(), stock = 10.0))
        try {
            tab("Meds")
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Take").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Take").performScrollTo().performClick()
            rule.waitUntil(5_000) { kotlinx.coroutines.runBlocking { app.db.meds().get(id)!!.stock } == 9.0 }
            rule.waitUntil(5_000) { rule.onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Undo").performClick()
            rule.waitUntil(5_000) { kotlinx.coroutines.runBlocking { app.db.meds().get(id)!!.stock } == 10.0 }
        } finally { com.malluwayne.batbloom.meds.Meds.delete(app, id) }
    }

    /** Before its time a dose can be logged as taken now, but not as taken at its time; after it, both. */
    @Test fun aDoseIsNotLoggedAtATimeStillToCome() = kotlinx.coroutines.runBlocking {
        val app = BatbloomApp.instance
        val now = java.time.LocalDateTime.now().withSecond(0).withNano(0)
        org.junit.Assume.assumeTrue("near midnight", now.hour in 2..21)
        val zone = java.time.ZoneId.systemDefault()
        val course = app.prefs.schedule.value
        // Only this medication on the screen.
        com.malluwayne.batbloom.quit.DoseAlarms.setCourseOn(app, false)
        try {
            for (hours in listOf(2L, -2L)) {
                val at = now.plusHours(hours)
                val id = com.malluwayne.batbloom.meds.Meds.save(app, com.malluwayne.batbloom.data.MedEntity(name = "Zzz pill", form = "Tablet", times = "${at.toLocalTime()}*1", startDate = now.toLocalDate().toString()))
                fun log() = kotlinx.coroutines.runBlocking { app.db.meds().slotLogs(now.toLocalDate().toString(), now.toLocalDate().plusDays(1).toString()).firstOrNull { it.medId == id } }
                try {
                    tab("Meds")
                    rule.waitUntil(5_000) { rule.onAllNodesWithText("Log").fetchSemanticsNodes().isNotEmpty() }
                    rule.onAllNodesWithText("Log").onFirst().performScrollTo().performClick(); rule.waitForIdle()
                    rule.onNodeWithText("Skip all").assertIsDisplayed()
                    val label = com.malluwayne.batbloom.ui.timeFmt.format(at)
                    org.junit.Assert.assertEquals("$hours h: its own time is offered", if (hours > 0) 0 else 1, rule.onAllNodes(androidx.compose.ui.test.hasTextExactly(label) and hasClickAction()).fetchSemanticsNodes().size)
                    // In the morning, picking the same time PM: still to come, so it says so and stays at now.
                    if (now.hour < 12 && hours > 0) {
                        rule.onNodeWithText("Other…").performClick(); rule.waitForIdle()
                        rule.onNodeWithText("PM").performClick()
                        rule.onNodeWithText("OK").performClick(); rule.waitForIdle()
                        rule.onNodeWithText("is still to come, so it can't be used.", substring = true).assertIsDisplayed()
                        rule.onNodeWithText("Other…").assertIsDisplayed()
                    }
                    rule.onAllNodesWithText("Log").onLast().performClick()
                    rule.waitUntil(5_000) { log() != null }
                    org.junit.Assert.assertTrue(log()!!.actedAt <= System.currentTimeMillis())
                    // Whatever asks for it, a time still to come becomes now.
                    val dose = com.malluwayne.batbloom.meds.MedSchedule.dosesOn(listOf(app.db.meds().get(id)!!), now.toLocalDate()).single()
                    com.malluwayne.batbloom.meds.Meds.undo(app, log()!!.id)
                    com.malluwayne.batbloom.ui.logDoses(app, listOf(com.malluwayne.batbloom.ui.DoseItem.Med(dose, null) to com.malluwayne.batbloom.data.DoseStatus.TAKEN), now.plusHours(1).atZone(zone).toInstant().toEpochMilli())
                    rule.waitUntil(5_000) { log() != null }
                    org.junit.Assert.assertTrue("logged in the future", log()!!.actedAt <= System.currentTimeMillis())
                } finally { com.malluwayne.batbloom.meds.Meds.delete(app, id) }
                rule.waitForIdle()
            }
        } finally { app.prefs.setSchedule(course) }
    }

    @Test fun addMedicationOpensAndCancels() {
        tab("Meds")
        rule.onNodeWithContentDescription("Add a medication").performClick(); rule.waitForIdle()
        rule.onNodeWithText("New medication").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Medications").assertIsDisplayed()
    }

    /** The confirm-before-log sheet opens fully and closes without logging anything. */
    @Test fun medLogSheetOpensAndCancels() {
        tab("Meds")
        // Today always has varenicline doses during the course; skip when outside it.
        if (rule.onAllNodesWithText("Log").fetchSemanticsNodes().isEmpty()) return
        rule.onAllNodesWithText("Log").onFirst().performClick(); rule.waitForIdle()
        rule.onNodeWithText("Skip all").assertIsDisplayed()
        rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Medications").assertIsDisplayed()
    }

    /** Dragging-free check that the duration slider is on screen with its value. */
    @Test fun focusSliderShows() {
        tab("Focus")
        rule.onNodeWithText("${BatbloomApp.instance.prefs.minutes.value} min").assertIsDisplayed()
    }

    /** Garden and adding a forgotten session moved into the Focus menu. */
    @Test fun focusMenuOpensGardenAndAddSession() {
        tab("Focus")
        rule.onNodeWithContentDescription("More").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Add a session").assertIsDisplayed()
        rule.onNodeWithText("Garden").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Awards").assertIsDisplayed()
    }

    /** The tab bar steps aside while a plant grows, Back still reaches the other tabs, and it returns afterwards. */
    @Test fun tabBarHidesDuringSession() {
        tab("Focus")
        rule.onNodeWithText("Start").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Clock mode").assertExists()
        rule.onNodeWithText("Exam").assertDoesNotExist()
        tab("Home") // the way out on the session screen
        rule.onAllNodesWithText("Exam").onFirst().assertIsDisplayed()
        rule.onNodeWithText("Open session").assertExists()
        val engine = com.malluwayne.batbloom.focus.FocusEngine
        engine.giveUp(BatbloomApp.instance)
        rule.waitUntil(10_000) { !engine.isActive }
        rule.runOnUiThread { engine.dismiss() }
    }

    @Test fun cravingBreathingOpensAndCloses() {
        tab("Quit")
        val quit = BatbloomApp.instance.prefs.quitDate.value
        if (quit == null) return
        rule.onAllNodes(hasScrollAction()).onFirst().performScrollToNode(hasText("Craving? Breathe"))
        rule.onNodeWithText("Craving? Breathe").performClick(); rule.waitForIdle()
        rule.onNodeWithText("The craving has passed").assertIsDisplayed()
    }
}
