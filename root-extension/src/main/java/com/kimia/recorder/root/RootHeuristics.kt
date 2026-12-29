package com.kimia.recorder.root

/**
 * Root *detection* heuristics. This module is deliberately read-only:
 *
 *  - it never modifies system state, mounts, permissions, or SELinux mode;
 *  - the only command it can ever execute is the fixed probe `su -c id`,
 *    and only when the user explicitly taps "Run root probe" in the UI
 *    (the Android-side runner enforces this allowlist);
 *  - it does not touch game memory, spoof device identity, or force CPU/GPU
 *    frequencies. There is intentionally no API here for any of that.
 *
 * Everything is behind injected probes so the logic is host-testable without
 * an Android device.
 */
object RootHeuristics {

    /** Well-known locations of su binaries and root-management apps/data. */
    val SU_PATHS: List<String> = listOf(
        "/system/bin/su",
        "/system/xbin/su",
        "/sbin/su",
        "/system/sbin/su",
        "/system/bin/.ext/.su",
        "/vendor/bin/su",
        "/su/bin/su",
    )

    val BUSYBOX_PATHS: List<String> = listOf(
        "/system/xbin/busybox",
        "/system/bin/busybox",
        "/sbin/busybox",
    )

    /** Packages of common root managers (presence is an indicator, not proof). */
    val ROOT_MANAGER_PACKAGES: List<String> = listOf(
        "com.topjohnwu.magisk",       // Magisk
        "me.weishu.kernelsu",         // KernelSU manager
        "me.bmax.apatch",             // APatch
        "eu.chainfire.supersu",       // SuperSU (legacy)
        "com.noshufou.android.su",    // Superuser (legacy)
    )

    enum class RootState {
        /** No indicators found. The normal state on a stock device. */
        NOT_ROOT,

        /** Some indicators, none conclusive. */

        LIKELY_ROOT,

        /** `su -c id` executed by explicit user action returned uid=0. */
        CONFIRMED_ROOT,
    }

    data class RootAssessment(
        val state: RootState,
        /** Human-readable indicator descriptions, for the diagnostics screen. */
        val indicators: List<String>,
        val suBinaryPath: String?,
        val busyboxPath: String?,
    )

    /** Filesystem/package probes. Android implementations live in the app module. */
    fun interface FileProbe {
        fun exists(path: String): Boolean
    }

    fun interface PackageProbe {
        fun isInstalled(packageName: String): Boolean
    }

    /**
     * Heuristic-only assessment (no command execution). Never returns
     * [RootState.CONFIRMED_ROOT]; confirmation requires [confirmWithSuProbe].
     */
    fun assessHeuristics(
        fileProbe: FileProbe,
        packageProbe: PackageProbe,
        buildTags: String?,
    ): RootAssessment {
        val indicators = mutableListOf<String>()

        val suPath = SU_PATHS.firstOrNull(fileProbe::exists)
        if (suPath != null) indicators += "su binary present at $suPath"

        val busyboxPath = BUSYBOX_PATHS.firstOrNull(fileProbe::exists)
        if (busyboxPath != null) indicators += "busybox present at $busyboxPath"

        if (buildTags != null && "test-keys" in buildTags) {
            indicators += "build tags contain test-keys ($buildTags)"
        }

        for (pkg in ROOT_MANAGER_PACKAGES) {
            if (packageProbe.isInstalled(pkg)) {
                indicators += "root manager package installed: $pkg"
            }
        }

        val state = if (indicators.isEmpty()) RootState.NOT_ROOT else RootState.LIKELY_ROOT
        return RootAssessment(
            state = state,
            indicators = indicators,
            suBinaryPath = suPath,
            busyboxPath = busyboxPath,
        )
    }

    /**
     * The ONLY privileged probe this app can run, and only on explicit user
     * action. [runIdCommand] must execute exactly `su -c id` with a timeout
     * and return its stdout (null on timeout/failure/no su). CONFIRMED_ROOT
     * requires the output to contain `uid=0`.
     */
    fun confirmWithSuProbe(
        base: RootAssessment,
        runIdCommand: () -> String?,
    ): RootAssessment {
        val output = runIdCommand() ?: return base
        return if (output.contains("uid=0")) {
            base.copy(
                state = RootState.CONFIRMED_ROOT,
                indicators = base.indicators + "`su -c id` returned uid=0 (user-approved probe)",
            )
        } else {
            base
        }
    }
}
