package com.wangzan101.mika.bankmode

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku

/** Launcher screen: explains the feature and exposes the two transitions. */
class SettingsActivity : Activity() {
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        statusView = findViewById(R.id.status)
        findViewById<Button>(R.id.button_freeze).setOnClickListener {
            startAction(BankModeActionActivity.ACTION_FREEZE)
        }
        findViewById<Button>(R.id.button_restore).setOnClickListener {
            startAction(BankModeActionActivity.ACTION_UNFREEZE)
        }
        findViewById<Button>(R.id.button_open_shizuku).setOnClickListener {
            openShizuku()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val granted = running && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val frozen = PrefsBankModeStore(this).load().frozen
        val firstLine = getString(
            if (frozen) R.string.status_bank_mode_active else R.string.status_bank_mode_inactive,
        )
        val secondLine = getString(
            when {
                !running -> R.string.status_shizuku_not_running
                !granted -> R.string.status_shizuku_not_granted
                else -> R.string.status_shizuku_ready
            },
        )
        statusView.text = getString(R.string.status_format, firstLine, secondLine)
    }

    private fun startAction(action: String) {
        val intent = Intent(this, BankModeActionActivity::class.java).setAction(action)
        runCatching { startActivity(intent) }.onFailure { error ->
            Toast.makeText(
                applicationContext,
                getString(R.string.toast_action_failed, error.message ?: getString(R.string.unknown_error)),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch == null) {
            Toast.makeText(applicationContext, R.string.toast_shizuku_not_installed, Toast.LENGTH_LONG).show()
            return
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(launch) }.onFailure {
            Toast.makeText(applicationContext, R.string.toast_open_shizuku_failed, Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    }
}
