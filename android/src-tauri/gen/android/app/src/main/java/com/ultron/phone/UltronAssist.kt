package com.ultron.phone

import android.app.*
import android.content.*
import android.net.Uri
import android.os.*
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.EditText
import android.widget.Toast

fun ultronRecognizer(c: Context): SpeechRecognizer {
    val all = c.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
    val s = listOf("com.google.android.googlequicksearchbox", "com.google.android.tts")
        .firstNotNullOfOrNull { p -> all.find { it.serviceInfo.packageName == p } }?.serviceInfo
    return if (s == null) SpeechRecognizer.createSpeechRecognizer(c)
    else SpeechRecognizer.createSpeechRecognizer(c, ComponentName(s.packageName, s.name))
}

class UltronService : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "OFF") {
            stopForeground(true)
            stopSelf()
            return START_NOT_STICKY
        }
        val flag = PendingIntent.FLAG_IMMUTABLE
        val talk = PendingIntent.getActivity(this, 1,
            Intent(this, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), flag)
        val off = PendingIntent.getService(this, 2,
            Intent(this, UltronService::class.java).setAction("OFF"), flag)
        val b = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel("ultron", "Ultron Assist", NotificationManager.IMPORTANCE_LOW))
            Notification.Builder(this, "ultron")
        } else Notification.Builder(this)
        startForeground(7, b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Ultron chalu hai").setContentText("Bolne ke liye tap karo")
            .setContentIntent(talk).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "BOLO", talk).build())
            .addAction(Notification.Action.Builder(null, "OFF", off).build())
            .build())
        return START_STICKY
    }
}

class AssistActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission("android.permission.POST_NOTIFICATIONS") != 0) {
            requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        } else begin()
    }

    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) = begin()

    private fun begin() {
        val svc = Intent(this, UltronService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN"), 2)
        } catch (e: Exception) { typeIt() }
    }

    override fun onActivityResult(q: Int, r: Int, d: Intent?) {
        val t = d?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (t == null) typeIt() else run(t)
    }

    private fun typeIt() {
        val e = EditText(this)
        e.hint = "open youtube / alarm 6:30 am"
        AlertDialog.Builder(this).setTitle("Ultron").setView(e)
            .setPositiveButton("OK") { _, _ -> run(e.text.toString()) }
            .setOnDismissListener { finish() }.show()
    }

    private fun go(i: Intent) = startActivity(i)
    private fun web(u: String) = go(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
    private fun say(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
    private fun strip(t: String, words: String) =
        t.replace(Regex("\\b($words)\\b"), " ").replace(Regex("\\s+"), " ").trim()

    private fun run(raw: String) {
        val t = raw.lowercase().replace("a.m.", "am").replace("p.m.", "pm")
        fun has(w: String) = Regex("\\b($w)\\b").containsMatchIn(t)
        try {
            val timer = Regex("(\\d+)\\s*(second|minute|hour|ghant)").find(t)
            val time = Regex("(\\d{1,2})(?:[:. ](\\d{2}))?").find(t)
            if (has("timer") && timer != null) {
                val n = timer.groupValues[1].toInt()
                val mul = when (timer.groupValues[2]) { "second" -> 1; "minute" -> 60; else -> 3600 }
                go(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, n * mul))
            } else if (has("alarm")) {
                if (time == null) go(Intent(AlarmClock.ACTION_SHOW_ALARMS)) else {
                    var h = time.groupValues[1].toInt()
                    if (has("pm|shaam|sham|raat") && h < 12) h += 12
                    if (has("am|subah") && h == 12) h = 0
                    go(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, h)
                        .putExtra(AlarmClock.EXTRA_MINUTES, time.groupValues[2].toIntOrNull() ?: 0))
                }
            } else if (has("torch|flashlight")) {
                val cm = getSystemService(android.hardware.camera2.CameraManager::class.java)
                cm.setTorchMode(cm.cameraIdList[0], !has("off|band|bandh"))
            } else if (has("volume")) {
                val a = getSystemService(android.media.AudioManager::class.java)
                a.adjustStreamVolume(3, if (has("down|kam|low")) -1 else 1, 1)
            } else if (has("call|dial")) {
                val num = t.filter { it.isDigit() || it == '+' }
                go(if (num.isEmpty()) Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people"))
                   else Intent(Intent.ACTION_DIAL, Uri.parse("tel:$num")))
            } else if (has("open|launch|kholo|khol")) {
                val name = strip(t, "open|launch|kholo|khol|do|karo|app|please|ultron").replace(" ", "")
                val apps = packageManager.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                    .map { it.loadLabel(packageManager).toString().lowercase().replace(" ", "") to it.activityInfo.packageName }
                val app = if (name.isEmpty()) null else
                    apps.find { it.first == name } ?: apps.find { it.first.contains(name) }
                if (app != null) go(packageManager.getLaunchIntentForPackage(app.second)!!)
                else if (has("settings")) go(Intent(Settings.ACTION_SETTINGS))
                else say("App nahi mila: $name")
            } else if (has("camera")) {
                go(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            } else if (has("play|youtube|gaana|song")) {
                val q = strip(t, "play|youtube|on|par|pe|chalao|bajao|ultron")
                web("https://www.youtube.com/results?search_query=" + Uri.encode(q))
            } else if (has("navigate|map|maps|rasta")) {
                val q = strip(t, "navigate|to|map|maps|rasta|dikhao|ultron")
                web("https://www.google.com/maps/search/" + Uri.encode(q))
            } else web("https://www.google.com/search?q=" + Uri.encode(raw))
        } catch (e: Exception) { say("Ye nahi ho paya: ${e.message}") }
        finish()
    }
}
