package com.jarvis.ai

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Path
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.telecom.TelecomManager

class JarvisAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { super.onServiceConnected(); instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    fun answerIncomingCall(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        return try { (getSystemService(Context.TELECOM_SERVICE) as TelecomManager).acceptRingingCall(); true } catch (_: Exception) { false }
    }

    @Suppress("DEPRECATION")
    fun endActiveCall(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) return false
        return try { (getSystemService(Context.TELECOM_SERVICE) as TelecomManager).endCall() } catch (_: Exception) { false }
    }

    fun performGlobalNav(action: Int): Boolean = performGlobalAction(action)

    fun clickTextOnScreen(label: String): Boolean {
        if (label.isBlank()) return false
        val root = rootInActiveWindow ?: return false
        return try {
            for (node in root.findAccessibilityNodeInfosByText(label)) {
                var current: AccessibilityNodeInfo? = node
                while (current != null) {
                    if (current.isClickable && current.isEnabled && current.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
                    current = current.parent
                }
            }
            false
        } catch (_: Exception) { false } finally { root.recycle() }
    }

    fun typeText(value: String): Boolean {
        if (value.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        return try {
            val focus = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
            val args = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
            }
            focus.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        } catch (_: Exception) { false } finally { root.recycle() }
    }

    fun tapPoint(x: Int, y: Int): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || x < 0 || y < 0) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, 80)).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object { @Volatile var instance: JarvisAccessibilityService? = null; private set }
}
