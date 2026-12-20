package com.wangzan101.mika.bankmode

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import android.widget.Toast
import com.wangzan101.mika.bankmode.core.BankModeController
import rikka.shizuku.Shizuku

/**
 * Headless entry point used by the launcher shortcuts and the quick settings
 * tile. It only stays alive long enough to obtain Shizuku permission (if
 * needed) and run the requested transition.
 */
class BankModeActionActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var action: String? = null
    private var finished = false
    private var binderHandled = false
    private var started = false

    private val binderTimeout = Runnable {
        if (!binderHandled && !finished) {
            finishWithMessage(getString(R.string.toast_shizuku_not_running))
        }
    }

    private val binderListener = Shizuku.OnBinderReceivedListener {
        handler.post { onBinderReady() }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE) {
            runOnUiThread {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    startAction()
                } else {
                    finishWithMessage(getString(R.string.toast_permission_denied))
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setDimAmount(0f)
        action = intent?.action
        if (action != ACTION_FREEZE && action != ACTION_UNFREEZE && action != ACTION_TOGGLE) {
            finish()
            return
        }

        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
        }
        if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            handler.post { onBinderReady() }
        } else {
            handler.postDelayed(binderTimeout, BINDER_TIMEOUT_MS)
        }
    }

    private fun onBinderReady() {
        if (finished || binderHandled) return
        binderHandled = true
        handler.removeCallbacks(binderTimeout)
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            finishWithMessage(getString(R.string.toast_shizuku_not_running))
            return
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (granted) {
            startAction()
            return
        }
        Toast.makeText(applicationContext, R.string.toast_permission_needed, Toast.LENGTH_SHORT).show()
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (error: Throwable) {
            finishWithMessage(
                getString(
                    R.string.toast_action_failed,
                    error.message ?: getString(R.string.unknown_error),
                ),
            )
        }
    }

    private fun startAction() {
        if (finished || started) return
        started = true
        val requestedAction = action
        Thread({
            val message = try {
                val controller = BankModeController(ShizukuShell(), PrefsBankModeStore(applicationContext))
                val result = when (requestedAction) {
                    ACTION_FREEZE -> if (controller.freeze()) {
                        R.string.toast_freeze_done
                    } else {
                        R.string.toast_already_frozen
                    }
                    ACTION_UNFREEZE -> if (controller.unfreeze()) {
                        R.string.toast_unfreeze_done
                    } else {
                        R.string.toast_already_active
                    }
                    ACTION_TOGGLE -> if (controller.isFrozen()) {
                        if (controller.unfreeze()) R.string.toast_unfreeze_done else R.string.toast_already_active
                    } else {
                        if (controller.freeze()) R.string.toast_freeze_done else R.string.toast_already_frozen
                    }
                    else -> throw IllegalArgumentException("Unknown bank mode action")
                }
                getString(result)
            } catch (error: Throwable) {
                getString(
                    R.string.toast_action_failed,
                    error.message ?: getString(R.string.unknown_error),
                )
            }
            runOnUiThread {
                if (!isDestroyed) finishWithMessage(message)
            }
        }, "MikaBankModeAction").start()
    }

    private fun finishWithMessage(message: String) {
        if (finished) return
        finished = true
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        runCatching {
            TileService.requestListeningState(
                applicationContext,
                ComponentName(applicationContext, BankModeTileService::class.java),
            )
        }
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(binderTimeout)
        runCatching { Shizuku.removeBinderReceivedListener(binderListener) }
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_FREEZE = "com.wangzan101.mika.bankmode.action.FREEZE"
        const val ACTION_UNFREEZE = "com.wangzan101.mika.bankmode.action.UNFREEZE"
        const val ACTION_TOGGLE = "com.wangzan101.mika.bankmode.action.TOGGLE"

        private const val REQUEST_CODE = 1201
        private const val BINDER_TIMEOUT_MS = 5000L
    }
}
