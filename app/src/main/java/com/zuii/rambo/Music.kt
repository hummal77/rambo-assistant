package com.zuii.rambo

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Plays a song: YouTube (auto-plays the top result), YouTube Music or Spotify. */
object Music {
    private const val YT = "com.google.android.youtube"
    private const val YTM = "com.google.android.apps.youtube.music"
    private const val SPOTIFY = "com.spotify.music"

    /** Runs on a background thread: finds the top YouTube video for the song. */
    fun prepare(c: Context, cmd: Command) {
        val pref = Prefs.musicApp(c)
        val usesYoutube = when (pref) {
            "ytmusic" -> !Actions.isInstalled(c, YTM)
            "spotify" -> !Actions.isInstalled(c, SPOTIFY)
            else -> true
        }
        if (!usesYoutube) return
        val id = firstYouTubeId(query(cmd))
        if (id != null) cmd.json.put("_video_id", id)
    }

    fun play(c: Context, cmd: Command) {
        val q = query(cmd)
        when (Prefs.musicApp(c)) {
            "ytmusic" -> if (Actions.isInstalled(c, YTM) && playFromSearch(c, q, YTM)) return
            "spotify" -> if (Actions.isInstalled(c, SPOTIFY)) {
                RamboAccessibility.armMusic()
                if (playFromSearch(c, q, SPOTIFY)) return
            }
        }
        val id = cmd.s("_video_id")
        if (id.isNotBlank()) {
            val app = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                c.startActivity(app); return
            } catch (_: Exception) {}
            c.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/watch?v=$id")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        // Fallback: open YouTube search
        try {
            c.startActivity(
                Intent(Intent.ACTION_SEARCH).setPackage(YT).putExtra("query", q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            c.startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun query(cmd: Command) = cmd.s("query").ifBlank { "latest Pakistani songs" }

    private fun playFromSearch(c: Context, q: String, pkg: String): Boolean = try {
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .setPackage(pkg)
            .putExtra(SearchManager.QUERY, q)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        c.startActivity(i)
        true
    } catch (e: Exception) {
        false
    }

    private fun firstYouTubeId(q: String): String? = try {
        val url = URL("https://www.youtube.com/results?hl=en&search_query=" + URLEncoder.encode(q, "UTF-8"))
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.setRequestProperty(
            "User-Agent",
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
        )
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        val html = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(html)?.groupValues?.get(1)
    } catch (e: Exception) {
        null
    }
}
