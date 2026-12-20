package com.wangzan101.mika.bankmode.core

import com.wangzan101.mika.bankmode.MikaTargets

/** A command runner. Implementations must throw [ShellException] when a command fails. */
fun interface Shell {
    fun run(command: String): String
}

class ShellException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class BankModeState(
    val frozen: Boolean = false,
    val services: String? = null,
    val enabled: String? = null,
)

interface BankModeStore {
    fun load(): BankModeState

    fun save(state: BankModeState)

    fun clear()
}

class BankModeException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Freezes Mika for the time a sensitive app is in use and restores the exact
 * state afterwards.
 *
 * The accessibility service list and its enabled flag are snapshotted before
 * Mika is touched. On restore the package is enabled and started first because
 * a package that was force-stopped or disabled stays in Android's stopped state
 * until an activity is started; only then can its accessibility service bind
 * again. A separate package is used instead of Mika's own process so that the
 * restore controls remain reachable while Mika itself is disabled.
 */
class BankModeController(
    private val shell: Shell,
    private val store: BankModeStore,
    private val mikaPackage: String = MikaTargets.PACKAGE,
    private val mikaMainActivity: String = MikaTargets.MAIN_ACTIVITY,
    private val fallbackAccessibilityService: String = MikaTargets.ACCESSIBILITY_SERVICE,
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    fun isPackageInstalled(): Boolean = runCatching {
        shell.run("pm path $mikaPackage").lineSequence().any { it.trim().startsWith("package:") }
    }.getOrDefault(false)

    fun isPackageDisabled(): Boolean {
        val output = shell.run("pm list packages -d --user 0")
        return output.lineSequence().map { it.trim() }.any { it == "package:$mikaPackage" }
    }

    fun isFrozen(): Boolean = store.load().frozen || isPackageDisabled()

    /** @return true when this call entered bank mode, false when it was already active. */
    fun freeze(): Boolean {
        val state = store.load()
        if (state.frozen || isPackageDisabled()) return false
        if (!isPackageInstalled()) throw BankModeException("Mika is not installed on this phone.")

        val services = readSetting("enabled_accessibility_services")
        val enabled = readSetting("accessibility_enabled")
        store.save(BankModeState(frozen = true, services = services, enabled = enabled))
        try {
            val remaining = removeMikaServices(services, mikaPackage)
            if (remaining != services) {
                writeAccessibilityServices(remaining)
                if (remaining.isEmpty() && enabled != "0") writeAccessibilityEnabled("0")
            }
            shell.run("am force-stop $mikaPackage")
            shell.run("pm disable-user --user 0 $mikaPackage")
            if (!isPackageDisabled()) throw BankModeException("Mika is still enabled after disabling it.")
            if (hasMikaAccessibility()) throw BankModeException("Mika's accessibility service is still enabled.")
            return true
        } catch (error: Throwable) {
            if (error is InterruptedException) Thread.currentThread().interrupt()
            val restored = rollback(services, enabled)
            if (restored) store.clear()
            val detail = error.message ?: error.javaClass.simpleName
            throw BankModeException(
                if (restored) {
                    "Could not enter bank mode: $detail. Mika was restored."
                } else {
                    "Could not enter bank mode: $detail. Tap Restore Mika to retry recovery."
                },
                error,
            )
        }
    }

    /** @return true when this call left bank mode, false when there was nothing to restore. */
    fun unfreeze(): Boolean {
        val state = store.load()
        val packageDisabled = isPackageDisabled()
        if (!state.frozen && !packageDisabled) return false
        if (!isPackageInstalled()) {
            // Mika is gone; there is no package to restore and no accessibility setting to touch.
            store.clear()
            return false
        }

        val services = state.services
            ?: if (packageDisabled) fallbackAccessibilityService else ""
        val enabled = state.enabled
            ?: if (packageDisabled) "1" else ""
        try {
            if (packageDisabled || state.frozen) {
                shell.run("pm enable --user 0 $mikaPackage")
                shell.run("am start -n $mikaPackage/$mikaMainActivity")
                pause(1500)
            }
            val targetEnabled = enabled.ifEmpty { if (services.isEmpty()) "0" else "1" }
            writeAccessibilityServices(services)
            writeAccessibilityEnabled(targetEnabled)
            pause(1000)
            if (isPackageDisabled()) throw BankModeException("Mika is still disabled after restoring it.")
            if (services.isNotEmpty() && !hasMikaAccessibility()) {
                throw BankModeException("Mika's accessibility service did not come back.")
            }
            if (services.isNotEmpty() && targetEnabled == "1" &&
                shell.run("pidof $mikaPackage").trim().isEmpty()
            ) {
                throw BankModeException("Mika was enabled but did not start.")
            }
            store.clear()
            return true
        } catch (error: Throwable) {
            if (error is InterruptedException) Thread.currentThread().interrupt()
            val detail = error.message ?: error.javaClass.simpleName
            throw BankModeException("Could not exit bank mode: $detail", error)
        }
    }

    private fun rollback(services: String, enabled: String): Boolean = try {
        if (isPackageDisabled()) {
            shell.run("pm enable --user 0 $mikaPackage")
            shell.run("am start -n $mikaPackage/$mikaMainActivity")
            pause(1500)
        }
        writeAccessibilityServices(services)
        writeAccessibilityEnabled(enabled.ifEmpty { if (services.isEmpty()) "0" else "1" })
        pause(500)
        !isPackageDisabled()
    } catch (error: Throwable) {
        if (error is InterruptedException) Thread.currentThread().interrupt()
        false
    }

    private fun readSetting(key: String): String {
        val value = shell.run("settings get secure $key").trim()
        return if (value == "null") "" else value
    }

    private fun hasMikaAccessibility(): Boolean =
        readSetting("enabled_accessibility_services")
            .split(':')
            .any { it.trim().startsWith("$mikaPackage/") }

    private fun writeAccessibilityServices(services: String) {
        if (services.isEmpty()) {
            shell.run("settings delete secure enabled_accessibility_services")
        } else {
            shell.run("settings put secure enabled_accessibility_services ${shellQuote(services)}")
        }
    }

    private fun writeAccessibilityEnabled(enabled: String) {
        shell.run("settings put secure accessibility_enabled $enabled")
    }
}

/**
 * Removes only components that belong to [mikaPackage], leaving every other
 * accessibility service in the colon-separated setting untouched.
 */
fun removeMikaServices(services: String, mikaPackage: String): String =
    services.split(':')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.substringBefore('/') != mikaPackage }
        .joinToString(":")

internal fun shellQuote(value: String): String =
    "'" + value.replace("'", "'\"'\"'") + "'"
