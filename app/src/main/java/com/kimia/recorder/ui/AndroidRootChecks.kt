package com.kimia.recorder.ui

import android.content.Context
import android.content.pm.PackageManager
import com.kimia.recorder.root.RootHeuristics
import java.io.File
import kotlin.concurrent.thread

/**
 * Android implementations of the root module's probes.
 *
 * Security posture (enforced by tests/host/validate_static.py scanning the
 * whole repo): the ONLY command this app can execute is the fixed `su -c id`
 * probe below, run exclusively after the user taps "Run su probe". There is
 * no API here to run arbitrary commands, remount anything, or change device
 * state - on a rooted device or otherwise.
 */
object AndroidRootChecks {

    fun fileProbe(): RootHeuristics.FileProbe =
        RootHeuristics.FileProbe { path -> File(path).exists() }

    fun packageProbe(context: Context): RootHeuristics.PackageProbe =
        RootHeuristics.PackageProbe { packageName ->
            try {
                context.packageManager.getPackageInfo(packageName, 0)
                true
            } catch (e: PackageManager.NameNotFoundException) {
                false
            }
        }

    /**
     * Runs exactly `su -c id` with a hard timeout. Returns stdout, or null on
     * timeout / spawn failure / non-zero exit. Never receives user input.
     */
    fun runSuIdProbe(timeoutMs: Long = 3_000L): String? {
        val allowedCommand = listOf("su", "-c", "id")
        val process = try {
            ProcessBuilder(allowedCommand)
                .redirectErrorStream(true)
                .start()
        } catch (e: Exception) {
            return null
        }

        var output: String? = null
        val reader = thread(start = true, isDaemon = true, name = "kimia-su-probe") {
            output = try {
                process.inputStream.bufferedReader().readText()
            } catch (e: Exception) {
                null
            }
        }
        reader.join(timeoutMs)
        return if (reader.isAlive) {
            try {
                process.destroyForcibly()
            } catch (e: Exception) {
                // Already gone.
            }
            null
        } else {
            try {
                if (process.waitFor() == 0) output else null
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            }
        }
    }
}
