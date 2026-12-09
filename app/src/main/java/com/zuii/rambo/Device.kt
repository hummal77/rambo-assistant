package com.zuii.rambo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.Geocoder
import android.location.LocationManager
import android.media.AudioManager
import android.os.BatteryManager
import java.util.Locale

/** Torch, volume, battery. */
object Device {
    fun torch(c: Context, on: Boolean): Result {
        val cm = c.getSystemService(CameraManager::class.java)
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return Result("Is phone mein flash light nahi hai.")
        cm.setTorchMode(id, on)
        return Result(if (on) "Torch on." else "Torch off.")
    }

    fun volume(c: Context, state: String, level: Int, reply: String): Result {
        val am = c.getSystemService(AudioManager::class.java)
        val s = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(s)
        when (state) {
            "up" -> repeat(3) { am.adjustStreamVolume(s, AudioManager.ADJUST_RAISE, 0) }
            "down" -> repeat(3) { am.adjustStreamVolume(s, AudioManager.ADJUST_LOWER, 0) }
            "max" -> am.setStreamVolume(s, max, 0)
            "mute" -> am.setStreamVolume(s, 0, 0)
            "set" -> if (level in 0..100) am.setStreamVolume(s, (max * level) / 100, 0)
        }
        am.adjustStreamVolume(s, AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
        return Result(reply.ifBlank { "Volume set kar diya." })
    }

    fun batteryPercent(c: Context): Int =
        c.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
}

/** Rough location so Rambo can answer "Germany yahan se kitni door hai?". */
object Where {
    /** Fast: returns the saved place right away and refreshes it in the background (at most every 30 min). */
    fun describe(c: Context): String {
        val cached = Prefs.get(c, "where", "")
        val age = System.currentTimeMillis() - (Prefs.get(c, "where_at", "0").toLongOrNull() ?: 0L)
        if (cached.isNotBlank()) {
            if (age > 30 * 60 * 1000L) Thread { lookup(c.applicationContext) }.start()
            return cached
        }
        return lookup(c)
    }

    /** Makes sure we have GPS coordinates saved (call from a background thread). */
    fun ensureCoords(c: Context) {
        if (Prefs.get(c, "lat").isBlank()) lookup(c)
    }

    @Suppress("DEPRECATION")
    fun lookup(c: Context): String {
        val cached = Prefs.get(c, "where", "")
        if (c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            return cached.ifBlank { "unknown (probably Pakistan)" }
        }
        try {
            val lm = c.getSystemService(LocationManager::class.java)
            val loc = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (e: Exception) { null } }
                .maxByOrNull { it.time }
                ?: return cached.ifBlank { "unknown (probably Pakistan)" }
            var place = ""
            try {
                val a = Geocoder(c, Locale.ENGLISH).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()
                if (a != null) {
                    place = listOfNotNull(a.locality ?: a.subAdminArea, a.adminArea, a.countryName).joinToString(", ")
                }
            } catch (_: Exception) {}
            val d = "$place (lat %.3f, lng %.3f)".format(Locale.US, loc.latitude, loc.longitude).trim()
            Prefs.put(c, "where", d)
            Prefs.put(c, "where_at", System.currentTimeMillis().toString())
            Prefs.put(c, "lat", loc.latitude.toString())
            Prefs.put(c, "lng", loc.longitude.toString())
            return d
        } catch (e: Exception) {
            return cached.ifBlank { "unknown (probably Pakistan)" }
        }
    }
}
