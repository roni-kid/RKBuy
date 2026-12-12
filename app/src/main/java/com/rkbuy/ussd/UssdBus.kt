package com.rkbuy.ussd

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Structured representation of a USSD dialog window from com.android.phone.
 *
 * Safety: [messageText] and [buttons] contain ONLY non-editable text. Editable input fields are
 * never read; only [hasInputField] records whether an input box is present.
 */
data class UssdScreen(
    val packageName: String,
    val windowClass: String,
    val messageText: String,
    val hasInputField: Boolean,
    val buttons: List<String>,
    val isProgress: Boolean,
    val screenInteractive: Boolean,
    val keyguardLocked: Boolean,
    val timestampMillis: Long = System.currentTimeMillis(),
) {
    val screenState: String
        get() = "scr=${if (screenInteractive) "ON" else "OFF"} kg=${if (keyguardLocked) "LOCKED" else "UNLOCKED"}"
}

/**
 * In-process event bus passing structured [UssdScreen] updates from [UssdAccessibilityService]
 * to the USSD driver / test runner.
 */
object UssdBus {
    private val _screens = MutableSharedFlow<UssdScreen>(
        replay = 0,
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    /** Stream of distinct USSD screens as they appear. */
    val screens: SharedFlow<UssdScreen> = _screens.asSharedFlow()

    private val _latestScreen = MutableStateFlow<UssdScreen?>(null)
    /** Most recent USSD screen observed in the current session, or null when cleared. */
    val latestScreen: StateFlow<UssdScreen?> = _latestScreen.asStateFlow()

    fun emit(screen: UssdScreen) {
        _latestScreen.value = screen
        _screens.tryEmit(screen)
    }

    fun clearLatest() {
        _latestScreen.value = null
    }
}
