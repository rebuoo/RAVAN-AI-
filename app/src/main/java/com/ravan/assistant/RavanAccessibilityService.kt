package com.ravan.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent

class RavanAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile var active: RavanAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    fun performVoiceAction(action: String): String {
        if (rootInActiveWindow == null) return "Instagram screen active nahi hai. Pehle Instagram reel kholo."
        return when (action) {
            "scroll" -> {
                val width = resources.displayMetrics.widthPixels.toFloat()
                val height = resources.displayMetrics.heightPixels.toFloat()
                val path = Path().apply {
                    moveTo(width * 0.5f, height * 0.78f)
                    lineTo(width * 0.5f, height * 0.28f)
                }
                val gesture = GestureDescription.Builder()
                    .addStroke(GestureDescription.StrokeDescription(path, 80, 380))
                    .build()
                val sent = dispatchGesture(gesture, null, null)
                if (sent) "Instagram scroll kar diya." else "Scroll action nahi ho saka."
            }
            "like" -> {
                val root = rootInActiveWindow ?: return "Instagram screen nahi mili."
                val candidates = root.findAccessibilityNodeInfosByText("Like") ?: emptyList()
                val button = candidates.firstOrNull { node ->
                    val label = (node.contentDescription?.toString() ?: node.text?.toString() ?: "").trim()
                    label.equals("Like", ignoreCase = true) && !label.equals("Unlike", ignoreCase = true)
                }
                if (button == null) {
                    "Like button nahi mila. Ho sakta hai reel already liked ho ya Instagram language alag ho."
                } else {
                    var clickable: AccessibilityNodeInfo? = button
                    while (clickable != null && !clickable.isClickable) clickable = clickable.parent
                    if (clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) "Reel like kar di."
                    else "Like button click nahi ho saka."
                }
            }
            else -> "Action supported nahi hai."
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        if (active === this) active = null
        super.onDestroy()
    }
}
