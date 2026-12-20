package com.wangzan101.mika.bankmode

import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import com.wangzan101.mika.bankmode.core.Shell
import com.wangzan101.mika.bankmode.core.ShellException
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku

/**
 * Runs short shell commands with the privilege Shizuku grants to shell apps.
 *
 * The companion never asks for root. Everything it needs (reading and writing
 * secure settings, force-stopping Mika, enabling/disabling its package) is
 * allowed for the shell user that Shizuku already runs as.
 */
class ShizukuShell : Shell {
    override fun run(command: String): String {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            throw ShellException("Shizuku is not running.")
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!granted) throw ShellException("Shizuku permission is not granted.")

        val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
            ?: throw ShellException("Shizuku service is not available.")
        val process = service.newProcess(arrayOf("sh", "-c", "$command 2>&1"), null, null)
            ?: throw ShellException("Could not start a shell process.")
        val output = try {
            ParcelFileDescriptor.AutoCloseInputStream(process.inputStream).use { input ->
                input.readBytes().toString(Charsets.UTF_8)
            }
        } catch (error: Throwable) {
            runCatching { process.destroy() }
            throw ShellException("Could not read shell output.", error)
        }
        val exit = try {
            process.waitFor()
        } catch (error: Throwable) {
            throw ShellException("Shell command could not finish.", error)
        }
        if (exit != 0) {
            throw ShellException("$command failed (exit $exit): ${output.trim().take(240)}")
        }
        return output.trim()
    }
}
