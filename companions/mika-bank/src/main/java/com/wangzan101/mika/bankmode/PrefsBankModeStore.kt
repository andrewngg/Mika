package com.wangzan101.mika.bankmode

import android.content.Context
import com.wangzan101.mika.bankmode.core.BankModeState
import com.wangzan101.mika.bankmode.core.BankModeStore

/** Stores the pre-bank-mode accessibility state on this device. */
class PrefsBankModeStore(context: Context) : BankModeStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): BankModeState = BankModeState(
        frozen = prefs.getBoolean(KEY_FROZEN, false),
        services = prefs.getString(KEY_SERVICES, null),
        enabled = prefs.getString(KEY_ENABLED, null),
    )

    override fun save(state: BankModeState) {
        prefs.edit()
            .putBoolean(KEY_FROZEN, state.frozen)
            .putString(KEY_SERVICES, state.services)
            .putString(KEY_ENABLED, state.enabled)
            .apply()
    }

    override fun clear() {
        prefs.edit()
            .remove(KEY_FROZEN)
            .remove(KEY_SERVICES)
            .remove(KEY_ENABLED)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "bank_mode"
        private const val KEY_FROZEN = "frozen"
        private const val KEY_SERVICES = "services"
        private const val KEY_ENABLED = "enabled"
    }
}
