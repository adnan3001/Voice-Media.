package com.adnan.voiceshorts

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.media.*
import android.os.*
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import kotlin.math.roundToInt

class VoiceService : Service() {
    private lateinit var audio: AudioManager
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var worker: Thread? = null
    private var model: Model? = null
    private var started = false
    private var destroyed = false

    // Spoken phrase to volume percentage, e.g. "volume fifty percent" -> 50
    private val volumes: Map<String, Int> = listOf(
        "zero" to 0, "ten" to 10, "twenty" to 20, "twenty five" to 25, "thirty" to 30,
        "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "seventy five" to 75,
        "eighty" to 80, "ninety" to 90, "one hundred" to 100
    ).flatMap { (word, value) ->
        listOf("volume $word" to value, "volume $word percent" to value)
    }.toMap()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        if (started) return START_NOT_STICKY
        started = true
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        show("Loading...")
        StorageService.unpack(this, "model-en-us", "model",
            { m -> if (destroyed) m.close() else { model = m; listen(m) } },
            { e -> show("Model failed: ${e.message}") })
        return START_NOT_STICKY
    }

    private fun show(status: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("voice", "Listening", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, VoiceService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "voice")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Voice Shorts")
            .setContentText(status)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build())
    }

    @SuppressLint("MissingPermission")
    private fun listen(m: Model) {
        show("Listening on the glasses mic")
        running = true
        worker = Thread {
            val commands = listOf("next video", "previous video", "pause video", "play video",
                "like video", "volume up", "volume down") + volumes.keys + "[unk]"
            val recognizer = Recognizer(m, 16000f, JSONArray(commands).toString())
            val size = maxOf(8192, AudioRecord.getMinBufferSize(16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))
            val record = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16000,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            try {
                record.startRecording()
                val buffer = ShortArray(2048)
                while (running) {
                    val count = record.read(buffer, 0, buffer.size)
                    if (count < 0) break
                    if (recognizer.acceptWaveForm(buffer, count)) {
                        val command = JSONObject(recognizer.result).optString("text")
                        main.post { act(command) }
                    }
                }
            } finally {
                record.release()
                recognizer.close()
            }
        }.also { it.start() }
    }

    private fun act(command: String) {
        if (destroyed) return
        val percent = volumes[command]
        when {
            command == "volume up" -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            command == "volume down" -> audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
                AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            percent != null -> audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                (audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * percent / 100.0).roundToInt(),
                AudioManager.FLAG_SHOW_UI)
            else -> GestureService.instance?.perform(command)
        }
    }

    override fun onDestroy() {
        destroyed = true
        running = false
        worker?.join(1000)
        model?.close()
        super.onDestroy()
    }
}
