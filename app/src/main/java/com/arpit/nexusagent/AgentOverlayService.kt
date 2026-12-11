package com.arpit.nexusagent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

class AgentOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var edgeHandleView: View? = null
    private var commandPanelView: LinearLayout? = null
    private lateinit var edgeParams: WindowManager.LayoutParams
    private lateinit var panelParams: WindowManager.LayoutParams

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var activeTaskJob: Job? = null
    private var speechRecognizer: SpeechRecognizer? = null

    private lateinit var statusText: TextView
    private lateinit var commandInput: EditText
    private lateinit var micButton: Button

    override fun onCreate() {
        super.onCreate()
        startForegroundServiceNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        setupEdgeHandle()
        setupCommandPanel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundServiceNotification() {
        val channelId = "nexus_agent_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "NexusAgent Edge Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("NexusAgent Active")
                .setContentText("Side edge button taiyar hai")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("NexusAgent Active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        }

        startForeground(101, notification)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setupEdgeHandle() {
        val pill = View(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CC00E5FF"))
                cornerRadii = floatArrayOf(dp(12).toFloat(), dp(12).toFloat(), 0f, 0f, 0f, 0f, dp(12).toFloat(), dp(12).toFloat())
                setStroke(dp(1), Color.WHITE)
            }
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        edgeParams = WindowManager.LayoutParams(
            dp(14),
            dp(76),
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            y = 0
        }

        var initialY = 0
        var initialTouchY = 0f
        var isDragging = false
        var downTime = 0L

        pill.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialY = edgeParams.y
                    initialTouchY = event.rawY
                    isDragging = false
                    downTime = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaY = (event.rawY - initialTouchY).toInt()
                    if (abs(deltaY) > 12) {
                        isDragging = true
                        edgeParams.y = initialY + deltaY
                        windowManager.updateViewLayout(pill, edgeParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        val pressDuration = System.currentTimeMillis() - downTime
                        showCommandPanel(autoStartMic = pressDuration > 450)
                    }
                    true
                }
                else -> false
            }
        }

        edgeHandleView = pill
        windowManager.addView(pill, edgeParams)
    }

    private fun setupCommandPanel() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EE141824"))
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), Color.parseColor("#00E5FF"))
            }
            visibility = View.GONE
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "⚡ NexusAgent"
            setTextColor(Color.parseColor("#00E5FF"))
            textSize = 15f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val closeBtn = Button(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { hideCommandPanel() }
        }

        headerRow.addView(title)
        headerRow.addView(closeBtn)

        statusText = TextView(this).apply {
            text = "Bol kar ya likh kar command dein..."
            setTextColor(Color.LTGRAY)
            textSize = 13f
            setPadding(0, dp(4), 0, dp(8))
        }

        commandInput = EditText(this).apply {
            hint = "Jaise: Is text ko copy karke Chrome me search karo"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }

        micButton = Button(this).apply {
            text = "🎤 Bolen"
            setOnClickListener { startHindiVoiceInput() }
        }

        val runBtn = Button(this).apply {
            text = "▶ Run"
            setOnClickListener {
                val goal = commandInput.text.toString().trim()
                if (goal.isNotEmpty()) executeAutonomousGoal(goal)
            }
        }

        val stopBtn = Button(this).apply {
            text = "⏹ Stop"
            setOnClickListener {
                activeTaskJob?.cancel()
                statusText.text = "Task rok diya gaya."
            }
        }

        btnRow.addView(micButton)
        btnRow.addView(runBtn)
        btnRow.addView(stopBtn)

        container.addView(headerRow)
        container.addView(statusText)
        container.addView(commandInput)
        container.addView(btnRow)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        panelParams = WindowManager.LayoutParams(
            dp(320),
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(60)
        }

        commandPanelView = container
        windowManager.addView(container, panelParams)
    }

    private fun showCommandPanel(autoStartMic: Boolean = false) {
        edgeHandleView?.visibility = View.GONE
        commandPanelView?.visibility = View.VISIBLE
        if (autoStartMic) {
            startHindiVoiceInput()
        }
    }

    private fun hideCommandPanel() {
        speechRecognizer?.stopListening()
        commandPanelView?.visibility = View.GONE
        edgeHandleView?.visibility = View.VISIBLE
    }

    private fun startHindiVoiceInput() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "Voice recognition available nahi hai", Toast.LENGTH_SHORT).show()
            return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    statusText.text = "🎙️ Sun raha hoon... Hindi ya English me bolein"
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    statusText.text = "Samajh raha hoon..."
                }
                override fun onError(error: Int) {
                    statusText.text = "Awaaz samajh nahi aayi, dobara try karein."
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val spokenText = matches?.firstOrNull() ?: ""
                    if (spokenText.isNotEmpty()) {
                        commandInput.setText(spokenText)
                        executeAutonomousGoal(spokenText)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
        }
        speechRecognizer?.startListening(intent)
    }

    private fun executeAutonomousGoal(goal: String) {
        val prefs = getSharedPreferences("nexus_prefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("gemini_api_key", "")?.trim() ?: ""

        if (apiKey.isEmpty()) {
            statusText.text = "⚠️ Pehle app khol kar Gemini API Key save karein!"
            return
        }

        val accessService = NexusAccessibilityService.instance
        if (accessService == null) {
            statusText.text = "⚠️ Pehle Accessibility Service ON karein!"
            return
        }

        activeTaskJob?.cancel()
        activeTaskJob = serviceScope.launch {
            val history = mutableListOf<String>()

            for (step in 1..10) {
                // Temporarily hide overlay so Accessibility reads underlying app cleanly
                commandPanelView?.visibility = View.INVISIBLE
                delay(250)

                val screenJson = accessService.captureScreenUiJson()
                val currentPkg = accessService.getCurrentPackageName()

                commandPanelView?.visibility = View.VISIBLE
                statusText.text = "Step $step: Screen padh raha hoon..."

                val decision = try {
                    GeminiClient.decideNextStep(apiKey, goal, currentPkg, screenJson, history)
                } catch (e: Exception) {
                    statusText.text = "Error: ${e.localizedMessage}"
                    break
                }

                statusText.text = decision.thought
                history.add("${decision.action}(${decision.target}, ${decision.value})")

                when (decision.action) {
                    "COPY_TO_CLIPBOARD" -> {
                        accessService.copyToClipboard(decision.value)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(applicationContext, "Copied!", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "OPEN_APP" -> {
                        accessService.openAppByName(decision.target)
                    }
                    "CLICK_NODE" -> {
                        accessService.clickNodeById(decision.target)
                    }
                    "TYPE_TEXT" -> {
                        accessService.typeTextAndSubmit(decision.target, decision.value)
                    }
                    "SCROLL_DOWN" -> accessService.scrollScreen(true)
                    "SCROLL_UP" -> accessService.scrollScreen(false)
                    "BACK" -> accessService.performSystemAction("BACK")
                    "HOME" -> accessService.performSystemAction("HOME")
                    "FINISH" -> {
                        statusText.text = "✅ ${decision.value.ifEmpty { decision.thought }}"
                        break
                    }
                }

                delay(2000)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        activeTaskJob?.cancel()
        serviceScope.cancel()
        speechRecognizer?.destroy()
        edgeHandleView?.let { windowManager.removeView(it) }
        commandPanelView?.let { windowManager.removeView(it) }
    }
}
