package com.jubayed.baithak.work

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Asks for nothing, reads nothing and does nothing. Android gives the microphone to one app at a time, and WhatsApp
 * has it during a call; an app whose accessibility service is switched on is the exception. That matters only for
 * the second way in, a call on loudspeaker noted with the microphone.
 */
class Loudspeaker : AccessibilityService() {
    override fun onAccessibilityEvent(e: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
}
