package com.wangzan101.mika.bankmode.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BankModeControllerTest {
    private val packageName = "com.test.mika"
    private val service = "$packageName/$packageName.AccessibilityService"
    private val otherService = "com.example.other/com.example.other.Service"
    private val mainActivity = "$packageName.MainActivity"

    private fun controller(shell: FakeShell, store: FakeStore) = BankModeController(
        shell = shell,
        store = store,
        mikaPackage = packageName,
        mikaMainActivity = mainActivity,
        fallbackAccessibilityService = service,
        pause = {},
    )

    @Test
    fun removeMikaServicesKeepsOtherAccessibilityServices() {
        assertEquals(
            otherService,
            removeMikaServices("$service:$otherService", packageName),
        )
        assertEquals(
            otherService,
            removeMikaServices("$otherService:$service", packageName),
        )
        assertEquals("", removeMikaServices(service, packageName))
    }

    @Test
    fun freezeSavesBaselineAndDisablesMika() {
        val baseline = "$service:$otherService"
        val shell = FakeShell(services = baseline, enabled = "1")
        val store = FakeStore()

        assertTrue(controller(shell, store).freeze())

        assertTrue(shell.disabled)
        assertEquals(otherService, shell.services)
        assertEquals("1", shell.enabled)
        assertTrue(store.state.frozen)
        assertEquals(baseline, store.state.services)
        assertEquals("1", store.state.enabled)
        assertTrue(shell.commands.contains("am force-stop $packageName"))
        assertTrue(shell.commands.contains("pm disable-user --user 0 $packageName"))
    }

    @Test
    fun freezeWithNoAccessibilityServiceRemovesSettingAndTurnsItOff() {
        val shell = FakeShell(services = service, enabled = "1")
        val store = FakeStore()

        assertTrue(controller(shell, store).freeze())

        assertEquals("", shell.services)
        assertEquals("0", shell.enabled)
        assertTrue(shell.commands.contains("settings delete secure enabled_accessibility_services"))
        assertTrue(shell.commands.contains("settings put secure accessibility_enabled 0"))
    }

    @Test
    fun unfreezeRestoresAccessibilityAndClearsState() {
        val baseline = "$service:$otherService"
        val shell = FakeShell(services = otherService, enabled = "1", disabled = true)
        val store = FakeStore(BankModeState(frozen = true, services = baseline, enabled = "1"))

        assertTrue(controller(shell, store).unfreeze())

        assertFalse(shell.disabled)
        assertEquals(baseline, shell.services)
        assertEquals("1", shell.enabled)
        assertTrue(shell.commands.contains("pm enable --user 0 $packageName"))
        assertTrue(shell.commands.contains("am start -n $packageName/$mainActivity"))
        assertFalse(store.state.frozen)
        assertNull(store.state.services)
        assertNull(store.state.enabled)
        assertFalse(controller(shell, store).unfreeze())
    }

    @Test
    fun unfreezeWithoutSavedStateRecoversUsingKnownMikaService() {
        val shell = FakeShell(services = "", enabled = "0", disabled = true)
        val store = FakeStore()

        assertTrue(controller(shell, store).unfreeze())

        assertEquals(service, shell.services)
        assertEquals("1", shell.enabled)
        assertFalse(shell.disabled)
    }

    @Test
    fun failedFreezeRollsBackAccessibilityAndClearsState() {
        val baseline = "$service:$otherService"
        val shell = FakeShell(services = baseline, enabled = "1", failDisable = true)
        val store = FakeStore()

        try {
            controller(shell, store).freeze()
            fail("freeze should fail")
        } catch (error: BankModeException) {
            assertTrue(error.message.orEmpty().contains("Mika was restored"))
        }

        assertEquals(baseline, shell.services)
        assertEquals("1", shell.enabled)
        assertFalse(store.state.frozen)
        assertNull(store.state.services)
    }

    @Test
    fun freezeReportsMissingMikaInstallation() {
        val shell = FakeShell(installed = false)
        try {
            controller(shell, FakeStore()).freeze()
            fail("freeze should fail when Mika is not installed")
        } catch (error: BankModeException) {
            assertTrue(error.message.orEmpty().contains("not installed"))
        }
    }

    private class FakeShell(
        var services: String = "",
        var enabled: String = "",
        var disabled: Boolean = false,
        var installed: Boolean = true,
        private val failDisable: Boolean = false,
    ) : Shell {
        val commands = mutableListOf<String>()

        override fun run(command: String): String {
            commands += command
            return when {
                command == "pm path $PACKAGE" -> if (installed) "package:/data/app/example/base.apk" else ""
                command == "pm list packages -d --user 0" -> if (disabled) "package:$PACKAGE" else ""
                command == "pm disable-user --user 0 $PACKAGE" -> {
                    if (failDisable) throw ShellException("disable failed")
                    disabled = true
                    "Package $PACKAGE new state: disabled-user"
                }
                command == "pm enable --user 0 $PACKAGE" -> {
                    disabled = false
                    "Package $PACKAGE new state: enabled"
                }
                command == "am force-stop $PACKAGE" -> ""
                command.startsWith("am start -n $PACKAGE/") -> ""
                command == "pidof $PACKAGE" -> "4242"
                command == "settings get secure enabled_accessibility_services" -> services.ifEmpty { "null" }
                command == "settings get secure accessibility_enabled" -> enabled.ifEmpty { "null" }
                command == "settings delete secure enabled_accessibility_services" -> {
                    services = ""
                    ""
                }
                command.startsWith("settings put secure enabled_accessibility_services ") -> {
                    services = unquote(command.removePrefix("settings put secure enabled_accessibility_services "))
                    ""
                }
                command.startsWith("settings put secure accessibility_enabled ") -> {
                    enabled = command.substringAfterLast(' ')
                    ""
                }
                else -> throw AssertionError("Unexpected command: $command")
            }
        }

        private fun unquote(value: String): String =
            if (value.length >= 2 && value.startsWith("'") && value.endsWith("'")) {
                value.substring(1, value.length - 1).replace("'\"'\"'", "'")
            } else {
                value
            }
    }

    private class FakeStore(initial: BankModeState = BankModeState()) : BankModeStore {
        var state: BankModeState = initial

        override fun load(): BankModeState = state

        override fun save(state: BankModeState) {
            this.state = state
        }

        override fun clear() {
            state = BankModeState()
        }
    }

    companion object {
        private const val PACKAGE = "com.test.mika"
    }
}
