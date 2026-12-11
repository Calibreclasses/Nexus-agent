package com.arpit.nexusagent

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var statusSummary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("nexus_prefs", Context.MODE_PRIVATE)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 64)
        }

        val heading = TextView(this).apply {
            text = "⚡ NexusAgent Setup"
            textSize = 24f
        }

        statusSummary = TextView(this).apply {
            textSize = 14f
            setPadding(0, 16, 0, 32)
        }

        val apiKeyInput = EditText(this).apply {
            hint = "Yahan apni AIzaSy... Gemini API Key paste karein"
            setText(prefs.getString("gemini_api_key", ""))
        }

        val saveKeyBtn = Button(this).apply {
            text = "1. Save Gemini API Key"
            setOnClickListener {
                val key = apiKeyInput.text.toString().trim()
                prefs.edit().putString("gemini_api_key", key).apply()
                Toast.makeText(this@MainActivity, "API Key Saved!", Toast.LENGTH_SHORT).show()
                updatePermissionStatus()
            }
        }

        val overlayBtn = Button(this).apply {
            text = "2. Allow Side Edge Overlay Permission"
            setOnClickListener {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        val accessibilityBtn = Button(this).apply {
            text = "3. Enable Accessibility Service (Screen Control)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }

        val micNotifBtn = Button(this).apply {
            text = "4. Allow Microphone & Notification Permission"
            setOnClickListener {
                val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                ActivityCompat.requestPermissions(this@MainActivity, perms.toTypedArray(), 100)
            }
        }

        val batteryBtn = Button(this).apply {
            text = "5. Battery Unrestricted (Always-On ke liye)"
            setOnClickListener {
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }

        val startAgentBtn = Button(this).apply {
            text = "🚀 START SIDE EDGE AI BUTTON"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Pehle Overlay permission ON karein!", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                prefs.edit().putBoolean("overlay_enabled", true).apply()
                val intent = Intent(this@MainActivity, AgentOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                Toast.makeText(this@MainActivity, "Side button screen ke kinare aa gaya hai!", Toast.LENGTH_SHORT).show()
            }
        }

        val stopAgentBtn = Button(this).apply {
            text = "⏹ STOP SIDE AI BUTTON"
            setOnClickListener {
                prefs.edit().putBoolean("overlay_enabled", false).apply()
                stopService(Intent(this@MainActivity, AgentOverlayService::class.java))
                Toast.makeText(this@MainActivity, "Side button band kar diya gaya.", Toast.LENGTH_SHORT).show()
            }
        }

        rootLayout.addView(heading)
        rootLayout.addView(statusSummary)
        rootLayout.addView(apiKeyInput)
        rootLayout.addView(saveKeyBtn)
        rootLayout.addView(overlayBtn)
        rootLayout.addView(accessibilityBtn)
        rootLayout.addView(micNotifBtn)
        rootLayout.addView(batteryBtn)
        rootLayout.addView(startAgentBtn)
        rootLayout.addView(stopAgentBtn)

        val scrollView = ScrollView(this).apply { addView(rootLayout) }
        setContentView(scrollView)
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    private fun updatePermissionStatus() {
        val prefs = getSharedPreferences("nexus_prefs", Context.MODE_PRIVATE)
        val hasKey = !prefs.getString("gemini_api_key", "").isNullOrBlank()
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAccess = NexusAccessibilityService.instance != null
        val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)

        statusSummary.text = """
            Status Check:
            • Gemini API Key: ${if (hasKey) "✅ Saved" else "❌ Missing"}
            • Overlay Permission: ${if (hasOverlay) "✅ ON" else "❌ OFF"}
            • Accessibility Service: ${if (hasAccess) "✅ ON" else "❌ OFF"}
            • Microphone Permission: ${if (hasMic) "✅ ON" else "❌ OFF"}
            • Battery Unrestricted: ${if (batteryOk) "✅ ON" else "⚠️ Recommended"}
        """.trimIndent()
    }
}
