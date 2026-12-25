package com.adnan.voicemedia

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.*

class MainActivity : Activity() {
    private lateinit var airpods: Switch

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        airpods = Switch(this).apply {
            text = "Use AirPods mic"
            isChecked = prefs.getBoolean("airpods", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("airpods", on).apply() }
        }
        val auto = Switch(this).apply {
            text = "Automatic mic (phone while music plays)"
            isChecked = prefs.getBoolean("auto", true)
            airpods.isEnabled = !isChecked
            setOnCheckedChangeListener { _, on ->
                prefs.edit().putBoolean("auto", on).apply()
                airpods.isEnabled = !on
            }
        }
        val start = Button(this).apply { text = "Start listening"; setOnClickListener { begin() } }
        val stop = Button(this).apply {
            text = "Stop"
            setOnClickListener { stopService(Intent(this@MainActivity, VoiceService::class.java)) }
        }
        val help = TextView(this).apply {
            text = "Say: play music, pause music, next song, previous song, volume up, volume down, volume thirty percent, volume fifty percent (any ten, plus 25 and 75).\n\n" +
                "Connect AirPods before pressing Start. After changing a switch, press Stop, then Start."
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
            listOf(auto, airpods, start, stop, help).forEach { addView(it) }
        })
    }

    private fun begin() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) needed.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
        else startForegroundService(Intent(this, VoiceService::class.java))
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            startForegroundService(Intent(this, VoiceService::class.java))
    }
}
