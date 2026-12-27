package com.ravan.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var onText: ((String) -> Unit)? = null
    private var onStatus: ((String) -> Unit)? = null

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening() else onStatus?.invoke("Microphone permission is needed for voice input.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        setContent {
            var heard by remember { mutableStateOf("Tap the microphone and say: Hey RAVAN") }
            var status by remember { mutableStateOf("Ready") }
            onText = { heard = it; runCommand(it) { answer -> status = answer } }
            onStatus = { status = it }
            RavanScreen(
                heard = heard,
                status = status,
                onTalk = {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startListening()
                    else audioPermission.launch(Manifest.permission.RECORD_AUDIO)
                },
                onBubble = {
                    if (!Settings.canDrawOverlays(this)) {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                        status = "Allow display over other apps, then tap Floating Bubble again."
                    } else {
                        startService(Intent(this, FloatingBubbleService::class.java))
                        status = "Floating bubble enabled."
                    }
                },
                onEnroll = { status = "Voice enrollment is planned; a voice recording alone is not secure identity verification." },
                onStopBubble = { stopService(Intent(this, FloatingBubbleService::class.java)); status = "Floating bubble stopped." }
            )
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) tts?.language = Locale("hi", "IN")
    }

    private fun startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            onStatus?.invoke("Speech recognition is not available on this phone.")
            return
        }
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { onStatus?.invoke("Listening…") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { onStatus?.invoke("Thinking…") }
            override fun onError(error: Int) { onStatus?.invoke("Couldn't hear that clearly. Tap and try again.") }
            override fun onResults(results: Bundle?) {
                val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (words.isNullOrBlank()) onStatus?.invoke("No speech detected.") else onText?.invoke(words)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        recognizer?.startListening(intent)
    }

    private fun runCommand(raw: String, done: (String) -> Unit) {
        val q = raw.lowercase(Locale.ROOT)
        val reply = when {
            "time" in q || "समय" in q || "kitne baje" in q ->
                "Abhi " + SimpleDateFormat("hh:mm a", Locale("en", "IN")).format(Date()) + " baj rahe hain."
            "date" in q || "तारीख" in q || "aaj kya din" in q ->
                "Aaj " + SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("hi", "IN")).format(Date()) + " hai."
            "setting" in q || "सेटिंग" in q -> {
                startActivity(Intent(Settings.ACTION_SETTINGS)); "Settings khol raha hoon."
            }
            "wifi" in q -> {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)); "Wi-Fi settings khol raha hoon."
            }
            "bluetooth" in q -> {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); "Bluetooth settings khol raha hoon."
            }
            "search" in q || "google" in q || "dhundo" in q || "ढूंढ" in q || "kya hai" in q -> {
                val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", raw)
                try { startActivity(search); "Internet par search khol raha hoon." }
                catch (_: Exception) { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(raw)))); "Search khol raha hoon." }
            }
            else -> "Main abhi basic commands samajh sakta hoon. Internet search ke liye 'Google par … search karo' bolo."
        }
        tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "ravan_reply")
        done(reply)
    }

    override fun onDestroy() {
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun RavanScreen(
    heard: String, status: String, onTalk: () -> Unit, onBubble: () -> Unit,
    onEnroll: () -> Unit, onStopBubble: () -> Unit
) {
    val bg = Brush.verticalGradient(listOf(Color(0xFF080D18), Color(0xFF15152B), Color(0xFF080D18)))
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF00D9FF), background = Color(0xFF080D18))) {
        Column(
            Modifier.fillMaxSize().background(bg).padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically)
        ) {
            Text("R A V A N", color = Color(0xFF00D9FF), fontSize = 30.sp)
            Text("PERSONAL VOICE ASSISTANT", color = Color.LightGray, fontSize = 11.sp)
            Box(Modifier.size(150.dp).background(Color(0xFF102A42), CircleShape), contentAlignment = Alignment.Center) {
                Text("R", color = Color(0xFF00D9FF), fontSize = 76.sp)
            }
            Text(status, color = Color(0xFF9FEFFF))
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF20283A)), shape = RoundedCornerShape(18.dp)) {
                Text(heard, Modifier.fillMaxWidth().padding(18.dp), color = Color.White)
            }
            Button(onClick = onTalk, modifier = Modifier.fillMaxWidth().height(54.dp)) { Text("🎙  TAP TO TALK") }
            OutlinedButton(onClick = onBubble, modifier = Modifier.fillMaxWidth()) { Text("Enable Floating Bubble") }
            OutlinedButton(onClick = onStopBubble, modifier = Modifier.fillMaxWidth()) { Text("Stop Floating Bubble") }
            OutlinedButton(onClick = onEnroll, modifier = Modifier.fillMaxWidth()) { Text("Voice Setup / Enrollment") }
            Text("RAVAN • Early access build 0.1.0", color = Color.Gray, fontSize = 11.sp)
        }
    }
}
