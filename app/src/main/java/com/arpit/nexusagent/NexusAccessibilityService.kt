package com.arpit.nexusagent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

class NexusAccessibilityService : AccessibilityService() {

    companion object {
        var instance: NexusAccessibilityService? = null
    }

    private val nodeMap = mutableMapOf<Int, AccessibilityNodeInfo>()
    private var idCounter = 1

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Active screen state is queried on demand
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        instance = null
    }

    fun getCurrentPackageName(): String {
        return rootInActiveWindow?.packageName?.toString() ?: "unknown"
    }

    fun captureScreenUiJson(): String {
        nodeMap.clear()
        idCounter = 1
        val root = rootInActiveWindow ?: return "[]"
        val jsonArray = JSONArray()
        traverseNode(root, jsonArray)
        return jsonArray.toString()
    }

    private fun traverseNode(node: AccessibilityNodeInfo?, array: JSONArray) {
        if (node == null || !node.isVisibleToUser) return

        val text = node.text?.toString()?.trim() ?: ""
        val desc = node.contentDescription?.toString()?.trim() ?: ""
        val isClickable = node.isClickable
        val isEditable = node.isEditable

        if (text.isNotEmpty() || desc.isNotEmpty() || isClickable || isEditable) {
            val currentId = idCounter++
            nodeMap[currentId] = node

            val rect = Rect()
            node.getBoundsInScreen(rect)

            val obj = JSONObject().apply {
                put("id", currentId)
                if (text.isNotEmpty()) put("text", text)
                if (desc.isNotEmpty()) put("desc", desc)
                put("clickable", isClickable)
                put("editable", isEditable)
                put("bounds", "${rect.left},${rect.top},${rect.right},${rect.bottom}")
            }
            array.put(obj)
        }

        for (i in 0 until node.childCount) {
            traverseNode(node.getChild(i), array)
        }
    }

    fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("NexusAgent", text)
        clipboard.setPrimaryClip(clip)
    }

    fun openAppByName(appName: String): Boolean {
        val pm = packageManager
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val query = appName.lowercase().trim()

        for (resolveInfo in apps) {
            val label = resolveInfo.loadLabel(pm).toString().lowercase()
            val pkg = resolveInfo.activityInfo.packageName.lowercase()
            if (label.contains(query) || pkg.contains(query)) {
                val launchIntent = pm.getLaunchIntentForPackage(resolveInfo.activityInfo.packageName)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(launchIntent)
                    return true
                }
            }
        }
        return false
    }

    fun clickNodeById(idStr: String): Boolean {
        val id = idStr.toIntOrNull() ?: return false
        val node = nodeMap[id] ?: return false

        var targetNode: AccessibilityNodeInfo? = node
        while (targetNode != null) {
            if (targetNode.isClickable) {
                if (targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
            targetNode = targetNode.parent
        }

        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            dispatchTap(rect.centerX().toFloat(), rect.centerY().toFloat())
            return true
        }
        return false
    }

    fun typeTextAndSubmit(idStr: String, textToType: String): Boolean {
        val id = idStr.toIntOrNull()
        var targetNode = if (id != null) nodeMap[id] else null

        if (targetNode == null || !targetNode.isEditable) {
            targetNode = nodeMap.values.firstOrNull { it.isEditable }
        }
        if (targetNode == null) return false

        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, textToType)
        }
        val setSuccess = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            targetNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return setSuccess
    }

    fun scrollScreen(forward: Boolean) {
        val root = rootInActiveWindow ?: return
        val scrollable = findScrollableNode(root)
        val action = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        scrollable?.performAction(action)
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            val found = findScrollableNode(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    fun performSystemAction(actionType: String) {
        when (actionType) {
            "BACK" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "HOME" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "RECENTS" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        }
    }

    private fun dispatchTap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 80))
            .build()
        dispatchGesture(gesture, null, null)
    }
}
