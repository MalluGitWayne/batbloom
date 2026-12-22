package com.malluwayne.batbloom

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue

/** Tests that log doses or change settings only run on an emulator, so a real phone's data is never touched. */
fun assumeEmulator() {
    val allow = InstrumentationRegistry.getArguments().getString("allowDevice") == "true"
    val b = listOf(Build.FINGERPRINT, Build.HARDWARE, Build.PRODUCT).joinToString(" ").lowercase()
    assumeTrue("Not an emulator: skipped", allow || listOf("generic", "emulator", "goldfish", "ranchu", "sdk_gphone").any { it in b })
}

/** Keeps settings in files of its own, so a test can write them without changing the app's. */
class SeparatePrefs(base: Context) : ContextWrapper(base) {
    override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("test_$name", mode)
    override fun getApplicationContext(): Context = this
    /** Files too: a test's restore must not touch the app's own "undo" copy. */
    override fun getFilesDir() = java.io.File(super.getFilesDir(), "test").apply { mkdirs() }
}
