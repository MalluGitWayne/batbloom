package com.malluwayne.batbloom

import com.malluwayne.batbloom.update.SelfUpdate
import com.malluwayne.batbloom.update.Updates
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two checks that decide whether an update is offered and whether its link may be downloaded. */
class UpdatesTest {
    @Test fun newerVersions() {
        assertTrue(Updates.isNewer("1.47", "1.46"))
        assertTrue(Updates.isNewer("1.100", "1.99")) // numbers, not text
        assertTrue(Updates.isNewer("2.0", "1.46"))
        assertTrue(Updates.isNewer("1.46.1", "1.46"))
        assertFalse(Updates.isNewer("1.46", "1.46"))
        assertFalse(Updates.isNewer("1.9", "1.46"))
        assertFalse(Updates.isNewer("1.46", "1.46.0"))
    }

    @Test fun onlyThisProjectsReleaseFilesAreTrusted() {
        assertTrue(SelfUpdate.trusted("$GITHUB/releases/download/v1.47/batbloom-1.47.apk"))
        assertFalse(SelfUpdate.trusted(null))
        assertFalse(SelfUpdate.trusted("$GITHUB/releases/download/v1.47/notes.txt"))
        assertFalse(SelfUpdate.trusted("https://example.com/batbloom.apk"))
        assertFalse(SelfUpdate.trusted("http://github.com/MalluGitWayne/batbloom/releases/download/v1.47/batbloom.apk"))
        assertFalse(SelfUpdate.trusted("$GITHUB.example.com/releases/download/v1.47/batbloom.apk"))
    }

    private companion object { const val GITHUB = "https://github.com/MalluGitWayne/batbloom" }
}
