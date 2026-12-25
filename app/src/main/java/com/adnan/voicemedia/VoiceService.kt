package com.adnan.voicemedia

import android.annotation.SuppressLint
import android.app.*
import android.content.Intent
import android.media.*
import android.os.*
import android.view.KeyEvent
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.StorageService
import kotlin.math.roundToInt

class VoiceService : Service() {
    private lateinit var audio: AudioManager
    @Volatile private var running = false
    private var worker: Thread? = null
    private var model: Model? = null
    private var useAirpods = true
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
        useAirpods = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("airpods", true)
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
        val n = Notification.Builder(this, "voice")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Voice Media")
            .setContentText(status)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        startForeground(1, n)
    }

    @Suppress("DEPRECATION")
    private fun connectAirpods(): Boolean {
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT >= 31) {
            val bt = audio.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            return bt != null && audio.setCommunicationDevice(bt)
        }
        audio.startBluetoothSco()
        audio.isBluetoothScoOn = true
        return true
    }

    @SuppressLint("MissingPermission")
    private fun listen(m: Model) {
        val onAirpods = useAirpods && connectAirpods()
        if (useAirpods && !onAirpods) audio.mode = AudioManager.MODE_NORMAL
        show(if (onAirpods) "Listening on AirPods mic" else "Listening on phone mic")
        running = true
        worker = Thread {
            val rate = 16000
            val size = maxOf(8192, AudioRecord.getMinBufferSize(rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT))
            val source = if (onAirpods) MediaRecorder.AudioSource.VOICE_COMMUNICATION
                else MediaRecorder.AudioSource.VOICE_RECOGNITION
            val record = AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, size)
            val commands = listOf("play music", "pause music", "next song", "previous song",
                "volume up", "volume down") +
                volumes.keys + "[unk]"
            val words = JSONArray(commands).toString()
            val recognizer = Recognizer(m, rate.toFloat(), words)
            try {
                record.startRecording()
                val buffer = ShortArray(2048)
                while (running) {
                    val count = record.read(buffer, 0, buffer.size)
                    if (count < 0) break
                    if (recognizer.acceptWaveForm(buffer, count))
                        act(JSONObject(recognizer.result).optString("text"), onAirpods)
                }
            } finally {
                record.release()
                recognizer.close()
            }
        }.also { it.start() }
    }

    private fun act(command: String, onAirpods: Boolean) {
        when (command) {
            "play music" -> key(KeyEvent.KEYCODE_MEDIA_PLAY)
            "pause music" -> key(KeyEvent.KEYCODE_MEDIA_PAUSE)
            "next song" -> key(KeyEvent.KEYCODE_MEDIA_NEXT)
            "previous song" -> key(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            "volume up" -> step(AudioManager.ADJUST_RAISE, onAirpods)
            "volume down" -> step(AudioManager.ADJUST_LOWER, onAirpods)
            else -> volumes[command]?.let { volume(it, onAirpods) }
        }
    }

    private fun key(code: Int) {
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun step(direction: Int, onAirpods: Boolean) {
        val stream = if (onAirpods) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
        audio.adjustStreamVolume(stream, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun volume(percent: Int, onAirpods: Boolean) {
        val stream = if (onAirpods) AudioManager.STREAM_VOICE_CALL else AudioManager.STREAM_MUSIC
        val level = (audio.getStreamMaxVolume(stream) * percent / 100.0).roundToInt()
        audio.setStreamVolume(stream, level, AudioManager.FLAG_SHOW_UI)
    }

    @Suppress("DEPRECATION")
    override fun onDestroy() {
        destroyed = true
        running = false
        worker?.join(1000)
        model?.close()
        if (started && useAirpods) {
            if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice()
            else audio.stopBluetoothSco()
            audio.mode = AudioManager.MODE_NORMAL
        }
        super.onDestroy()
    }
}
