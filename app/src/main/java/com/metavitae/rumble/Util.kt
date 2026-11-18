package com.metavitae.rumble

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("rumble", Context.MODE_PRIVATE)
    fun sound(c: Context) = p(c).getBoolean("sound", true)
    fun setSound(c: Context, v: Boolean) = p(c).edit().putBoolean("sound", v).apply()
}

/**
 * The diary: plain lines in Android/data/com.metavitae.rumble/files/rumble.txt (game steps and test results only,
 * never pictures). CC reads it over adb after a test round.
 */
object Diary {
    fun file(c: Context) = File(c.getExternalFilesDir(null), "rumble.txt")
    fun write(c: Context, line: String) {
        runCatching {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            file(c).appendText("$stamp  $line\n")
        }
    }
}
