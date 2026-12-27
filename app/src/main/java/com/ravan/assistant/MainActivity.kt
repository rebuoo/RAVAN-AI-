package com.ravan.assistant

import android.Manifest
import android.content.Intent
import android.media.AudioManager
import android.provider.ContactsContract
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
    private var pendingContactCommand: String? = null

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListening() else onStatus?.invoke("Microphone permission denied. Allow it in phone Settings to use voice input.")
    }

    private val contactsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingContactCommand
        pendingContactCommand = null
        if (granted && pending != null) runCommand(pending) { answer -> onStatus?.invoke(answer) }
        else onStatus?.invoke("Contacts permission denied. Message by contact name is unavailable.")
    }

    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        onStatus?.invoke(if (granted) "Notifications allowed." else "Notifications denied. Background status alerts may not appear.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        setContent {
            var heard by remember { mutableStateOf("Tap the microphone and say: Hey RAVAN, YouTube kholo") }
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
                onStopBubble = { stopService(Intent(this, FloatingBubbleService::class.java)); status = "Floating bubble stopped." },
                onNotifications = {
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) status = "Notifications already allowed."
                        else notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else status = "Notification permission is not required on this Android version."
                }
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
            override fun onEndOfSpeech() { onStatus?.invoke("Command samajh raha hoon…") }
            override fun onError(error: Int) {
                onStatus?.invoke("Awaaz clear nahi mili (error $error). Mic dabakar dobara bolo.")
            }
            override fun onResults(results: Bundle?) {
                val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (words.isNullOrBlank()) onStatus?.invoke("Kuch sunai nahi diya. Dobara bolo.")
                else onText?.invoke(words)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }
        recognizer?.startListening(intent)
    }

    private fun launchApp(packageName: String): Boolean {
        return try {
            val launch = packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
                true
            } else if (android.os.Build.VERSION.SDK_INT >= 33) {
                val sender = packageManager.getLaunchIntentSenderForPackage(packageName)
                sender.sendIntent(this, 0, null, null, null)
                true
            } else false
        } catch (_: Exception) {
            false
        }
    }

    private fun openApp(packageName: String, label: String, webFallback: String? = null, done: (String) -> Unit) {
        if (launchApp(packageName)) {
            speak(" $label khol raha hoon.")
            done("$label khol diya.")
        } else if (webFallback != null) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webFallback)))
            speak("$label app nahi mili, website khol raha hoon.")
            done("$label app nahi mili; website khol di.")
        } else {
            speak("$label app is phone mein nahi mili.")
            done("$label app is phone mein install nahi hai.")
        }
    }

    private fun speak(message: String) {
        tts?.speak(message.trim(), TextToSpeech.QUEUE_FLUSH, null, "ravan_reply")
    }

    private fun runCommand(raw: String, done: (String) -> Unit) {
        val q = raw.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        when {
            // Handle common Hindi, Hinglish and English variations before falling back.
            listOf("normal mode", "ringer on", "silent off", "silent hatao", "silent band", "रिंगर चालू", "साइलेंट बंद", "साइलेंट हटाओ").any { it in q } -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                try {
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    val reply = "Ringer normal mode mein kar diya."; speak(reply); done(reply)
                } catch (_: SecurityException) {
                    val reply = "Ringer mode change nahi ho saka. Phone settings check karo."; speak(reply); done(reply)
                }
            }
            listOf("time", "समय", "कितने बजे", "kitne baje", "वक्त", "समय बताओ", "time batao", "घड़ी").any { it in q } -> {
                val reply = "Abhi " + SimpleDateFormat("hh:mm a", Locale("en", "IN")).format(Date()) + " baj rahe hain."
                speak(reply); done(reply)
            }
            listOf("date", "तारीख", "आज क्या दिन", "aaj kya din", "आज की तारीख").any { it in q } -> {
                val reply = "Aaj " + SimpleDateFormat("EEEE, dd MMMM yyyy", Locale("hi", "IN")).format(Date()) + " hai."
                speak(reply); done(reply)
            }
            listOf("whatsapp", "व्हाट्सएप", "व्हाट्स अप", "व्हाट्सऐप", "वाट्सएप").any { it in q } -> {
                openApp("com.whatsapp", "WhatsApp", "https://web.whatsapp.com", done)
            }
            (q.contains("instagram") || q.contains("इंस्टाग्राम") || q.contains("insta") || q.contains("इंस्टा") || q.contains("reel") || q.contains("रील")) && (q.contains("scroll") || q.contains("स्क्रॉल") || q.contains("नीचे")) -> {
                val service = RavanAccessibilityService.active
                if (service == null) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    val reply = "Accessibility settings kholo aur RAVAN service ON karo. Phir Instagram reel par wapas aakar command dobara bolo."
                    speak(reply); done(reply)
                } else {
                    val reply = service.performVoiceAction("scroll")
                    speak(reply); done(reply)
                }
            }
            (q.contains("instagram") || q.contains("इंस्टाग्राम") || q.contains("reel")) && (q.contains("like") || q.contains("लाइक")) -> {
                val service = RavanAccessibilityService.active
                if (service == null) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    val reply = "Reel like karne ke liye Accessibility settings mein RAVAN service ON karo. Phir reel par command dobara bolo."
                    speak(reply); done(reply)
                } else {
                    val reply = service.performVoiceAction("like")
                    speak(reply); done(reply)
                }
            }
            listOf("instagram", "इंस्टाग्राम", "insta", "इंस्टा").any { it in q } -> {
                openApp("com.instagram.android", "Instagram", "https://www.instagram.com", done)
            }
            listOf("chrome", "क्रोम", "browser", "ब्राउज़र").any { it in q } -> {
                openApp("com.android.chrome", "Chrome", "https://www.google.com", done)
            }
            listOf("maps", "map", "मैप", "मैप्स", "गूगल मैप").any { it in q } -> {
                openApp("com.google.android.apps.maps", "Google Maps", "https://maps.google.com", done)
            }
            listOf("gmail", "जीमेल", "email", "ईमेल").any { it in q } -> {
                openApp("com.google.android.gm", "Gmail", "https://mail.google.com", done)
            }
            listOf("volume up", "increase volume", "आवाज बढ़ा", "आवाज़ बढ़ा", "आवाज तेज", "आवाज़ तेज", "वॉल्यूम बढ़ा", "volume badhao", "awaaz badhao", "volume tez", "sound up", "तेज कर").any { it in q } -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                val reply = "Volume badha diya."; speak(reply); done(reply)
            }
            listOf("volume down", "decrease volume", "आवाज कम", "आवाज़ कम", "धीमा कर", "वॉल्यूम कम", "volume kam", "awaaz kam", "sound down", "कम कर").any { it in q } -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                val reply = "Volume kam kar diya."; speak(reply); done(reply)
            }
            listOf("mute", "silent", "फोन साइलेंट", "मोबाइल साइलेंट", "phone silent", "silent mode", "साइलेंट करो", "चुप करो", "ringer silent").any { it in q } -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                if (android.os.Build.VERSION.SDK_INT >= 23 && !(getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager).isNotificationPolicyAccessGranted) {
                    startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    val reply = "Silent mode ke liye Do Not Disturb access allow karo, phir command dobara bolo."
                    speak(reply); done(reply)
                } else {
                    try {
                        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
                        val reply = "Phone silent mode mein kar diya."; speak(reply); done(reply)
                    } catch (_: SecurityException) {
                        val reply = "Silent mode permission nahi mili. Settings mein Do Not Disturb access allow karo."
                        speak(reply); done(reply)
                    }
                }
            }
            listOf("call", "dial", "कॉल", "फोन लगाओ", "फोन करो", "कॉल करो", "मिलाओ").any { it in q } -> {
                val number = Regex("(?:\\+?\\d[\\d -]{7,}\\d)").find(raw)?.value?.replace(Regex("[^+0-9]"), "")
                val contactName = if (number.isNullOrBlank()) {
                    Regex("(?i)(?:call|dial)\\s+(.+)$").find(raw)?.groupValues?.get(1)?.trim() ?: Regex("(?i)(.+?)\\s+(?:ko|को)\\s+(?:call|कॉल)(?:\\s+(?:karo|करो))?$").find(raw)?.groupValues?.get(1)?.trim()
                } else null
                val resolvedNumber = if (!number.isNullOrBlank()) number else if (!contactName.isNullOrBlank()) {
                    if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                        pendingContactCommand = raw
                        contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                        done("Contact se call karne ke liye Contacts permission allow karo.")
                        return
                    }
                    try {
                        val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(contactName))
                        contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { cur ->
                            if (cur.moveToFirst()) cur.getString(0) else null
                        }
                    } catch (_: Exception) { null }
                } else null
                if (resolvedNumber.isNullOrBlank()) {
                    val reply = "Contact ya number nahi mila. Bolo: RAVAN call 9876543210, ya contact ka naam bolo."
                    speak(reply); done(reply)
                } else {
                    try {
                        startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$resolvedNumber")))
                        val reply = "Phone dialer khol diya. Number check karke Call button aap dabao."
                        speak(reply); done(reply)
                    } catch (_: Exception) {
                        val reply = "Phone dialer nahi khul saka."; speak(reply); done(reply)
                    }
                }
            }
            Regex("(?i)(send|message|sms|मैसेज|संदेश)").containsMatchIn(raw) -> {
                val nameMatch = Regex("(?i)(?:to|ko)\\s+(.+?)\\s+(?:say|bolo|message|कि|कहो)\\s+(.+)$").find(raw)
                val numberMatch = Regex("(?:\\+?\\d[\\d -]{7,}\\d)").find(raw)
                val bodyMatch = Regex("(?i)(?:say|bolo|kaho|कहो)\\s+(.+)$").find(raw) ?: Regex("(?i)message\\s+(?:bhejo\\s+)?(.+)$").find(raw)
                val body = bodyMatch?.groupValues?.get(1)?.trim()?.replace(Regex("(?i)^bhejo\\s+"), "")
                if (body.isNullOrBlank()) {
                    val reply = "Message ka text bhi bolo. Example: RAVAN, Abhishek ko message bhejo, bolo Hello."
                    speak(reply); done(reply)
                } else {
                    val number = numberMatch?.value?.replace(Regex("[^+0-9]"), "")
                    val contactName = nameMatch?.groupValues?.get(1)?.trim()
                    val resolvedNumber = if (!number.isNullOrBlank()) number else if (!contactName.isNullOrBlank()) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                            pendingContactCommand = raw
                            contactsPermission.launch(Manifest.permission.READ_CONTACTS)
                            done("Contacts permission allow karo; phir RAVAN message draft banayega.")
                            return
                        }
                        try {
                            val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(contactName))
                            contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { cur ->
                                if (cur.moveToFirst()) cur.getString(0) else null
                            }
                        } catch (_: Exception) { null }
                    } else null
                    if (resolvedNumber.isNullOrBlank()) {
                        val reply = "Contact nahi mila. Contact name sahi bolo ya number ke saath command do."
                        speak(reply); done(reply)
                    } else {
                        val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$resolvedNumber")).apply {
                            putExtra("sms_body", body)
                        }
                        try {
                            startActivity(sms)
                            val reply = "Message draft ready hai. SMS app mein check karke Send dabao."
                            speak(reply); done(reply)
                        } catch (_: Exception) {
                            val reply = "SMS app nahi khul saki."; speak(reply); done(reply)
                        }
                    }
                }
            }
            listOf("camera", "कैमरा", "कैमरा खोल").any { it in q } -> {
                try {
                    startActivity(Intent("android.media.action.IMAGE_CAPTURE"))
                    val reply = "Camera khol raha hoon."; speak(reply); done(reply)
                } catch (_: Exception) { val reply = "Camera nahi khul saka."; speak(reply); done(reply) }
            }
            listOf("calculator", "कैलकुलेटर", "गणना").any { it in q } -> {
                try {
                    startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR))
                    val reply = "Calculator khol raha hoon."; speak(reply); done(reply)
                } catch (_: Exception) { val reply = "Calculator nahi mila."; speak(reply); done(reply) }
            }
            listOf("setting", "सेटिंग", "सेटिंग्स").any { it in q } -> {
                startActivity(Intent(Settings.ACTION_SETTINGS))
                val reply = "Settings khol raha hoon."; speak(reply); done(reply)
            }
            listOf("wifi", "वाईफाई", "वाई फाई").any { it in q } -> {
                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                val reply = "Wi-Fi settings khol raha hoon."; speak(reply); done(reply)
            }
            listOf("bluetooth", "ब्लूटूथ").any { it in q } -> {
                startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                val reply = "Bluetooth settings khol raha hoon."; speak(reply); done(reply)
            }
            (q.contains("youtube") || q.contains("यूट्यूब") || q.contains("yt")) && listOf("search", "सर्च", "dhundo", "ढूंढ", "खोजो", "par", "पे", "पर").any { it in q } -> {
                val cleaned = raw.replace(Regex("(?i)\\b(hey )?ravan\\b"), "")
                    .replace(Regex("(?i)\\b(youtube|you tube|yt|search|search karo|search kar|on youtube|youtube par|youtube pe)\\b"), "")
                    .replace(Regex("(यूट्यूब|सर्च करो|सर्च|पर|पे|ढूंढो|खोजो)"), "")
                    .trim()
                val url = "https://www.youtube.com/results?search_query=" + Uri.encode(cleaned.ifBlank { raw })
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                val reply = "YouTube par search khol raha hoon."; speak(reply); done(reply)
            }
            listOf("youtube", "यूट्यूब", "यू ट्यूब", "you tube", "yt", "यूट्यूब चलाओ").any { it in q } -> {
                openApp("com.google.android.youtube", "YouTube", "https://www.youtube.com", done)
            }
            listOf("search", "google par", "google pe", "google me", "google mein", "dhundo", "dhoondo", "khojo", "ढूंढो", "ढूंढ", "खोजो", "सर्च", "गूगल पर", "गूगल पे", "गूगल में", "गूगल मे").any { it in q } -> {
                val cleaned = raw.replace(Regex("(?i)\\b(hey )?ravan\\b"), "")
                    .replace(Regex("(?i)\\b(please|plz|bolo|bol|google par|google pe|google me|google mein|search karo|search kar|search|dhundo|dhoondo|khojo)\\b"), "")
                    .replace(Regex("(बोलो|बताओ|गूगल पर|गूगल पे|गूगल में|गूगल मे|सर्च करो|सर्च|ढूंढो|ढूंढ|खोजो)"), "")
                    .trim()
                val url = "https://www.google.com/search?q=" + Uri.encode(cleaned.ifBlank { raw })
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                val reply = "Google par search khol raha hoon."; speak(reply); done(reply)
            }
            else -> {
                val reply = "Ye command abhi samajh nahi aayi. App kholo: YouTube kholo, Instagram kholo, WhatsApp kholo, Camera kholo. Volume badhao ya time batao. Search ke liye clearly bolo: Google par search karo."
                speak(reply); done(reply)
            }
        }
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
    onEnroll: () -> Unit, onStopBubble: () -> Unit, onNotifications: () -> Unit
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
            OutlinedButton(onClick = onNotifications, modifier = Modifier.fillMaxWidth()) { Text("Allow Notifications") }
            Text("Permissions are requested only when a feature needs them. RAVAN does not bypass phone permissions.", color = Color.LightGray, fontSize = 11.sp)
            OutlinedButton(onClick = onEnroll, modifier = Modifier.fillMaxWidth()) { Text("Voice Setup / Enrollment") }
            Text("RAVAN • Version 0.7.0", color = Color.Gray, fontSize = 11.sp)
        }
    }
}
