package com.zuii.rambo

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock

/** What happened after doing a command. */
data class Result(
    val reply: String,                 // shown on screen (Roman Urdu)
    val launched: Boolean = false,     // another app was opened
    val listenAgain: Boolean = false,  // Rambo asked a question
    val speak: String? = null,         // what the voice reads (Hindi/Urdu script for a natural accent)
    val quiet: Boolean = false         // don't talk (e.g. music is starting)
)

/** Turns a Command into a real action on the phone. */
object Actions {

    /** Slow work that must not run on the UI thread (called before execute). */
    fun prepare(c: Context, cmd: Command) {
        if (cmd.action == "play_music") Music.prepare(c, cmd)
    }

    fun execute(a: Activity, cmd: Command): Result {
        val r = perform(a, cmd)
        // If we kept the AI's own reply, also use its Hindi/Urdu-script version for the voice.
        val sp = cmd.s("speak")
        return if (sp.isNotBlank() && r.reply == cmd.reply) r.copy(speak = sp) else r
    }

    private fun perform(a: Activity, cmd: Command): Result {
        val reply = cmd.reply
        val raha = G.raha(a)
        return try {
            when (cmd.action) {
                "set_alarm" -> alarm(a, cmd)
                "set_timer" -> timer(a, cmd)
                "set_reminder" -> Reminders.fromCommand(a, cmd)
                "play_music" -> {
                    Music.play(a, cmd)
                    Result(reply.ifBlank { "Chala $raha hun." }, launched = true, quiet = true)
                }
                "open_app" -> openApp(a, cmd)
                "whatsapp_message" -> WhatsApp.send(a, cmd.s("contact"), cmd.s("message"), reply)
                "call" -> call(a, cmd)
                "flashlight" -> Device.torch(a, cmd.s("state") != "off")
                "volume" -> Device.volume(a, cmd.s("state"), cmd.i("level", -1), reply)
                "stop" -> {
                    Speaker.stop()
                    PhoneCtl.stopRinging(a)
                    Result(reply.ifBlank { "Theek hai." })
                }
                "media" -> PhoneCtl.media(a, cmd.s("control"))
                "screenshot" -> PhoneCtl.global(a, "screenshot")
                "lock_phone" -> PhoneCtl.global(a, "lock")
                "navigate" -> PhoneCtl.navigate(a, cmd.s("destination"))
                "open_settings" -> PhoneCtl.openSettings(a, cmd.s("panel"))
                "brightness" -> PhoneCtl.brightness(a, cmd.s("state"), cmd.i("level", -1), reply)
                "find_phone" -> PhoneCtl.findPhone(a)
                "missed_calls" -> PhoneCtl.missedCalls(a)
                "read_messages" -> PhoneCtl.readMessages(a, cmd.s("contact"))
                "reply_message" -> PhoneCtl.replyMessage(a, cmd.s("contact"), cmd.s("message"))
                "remember" -> {
                    Memory.remember(a, cmd.s("fact"))
                    Result(reply.ifBlank { "Yaad kar liya." })
                }
                "forget" -> {
                    val n = Memory.forget(a, cmd.s("fact"))
                    Result(if (n > 0) reply.ifBlank { "Bhula diya." } else "Aisi koi baat yaad nahi thi.")
                }
                "add_todo" -> {
                    Memory.addTodo(a, cmd.s("task"))
                    Result(reply.ifBlank { "To-do list mein likh diya." })
                }
                "done_todo" -> {
                    val t = Memory.doneTodo(a, cmd.s("task"))
                    Result(if (t != null) reply.ifBlank { "\u2713 $t ho gaya." } else "Yeh kaam list mein nahi mila.")
                }
                else -> Result(reply.ifBlank { "Hmm, yeh samajh nahi aaya. Dobara bolo?" }, listenAgain = cmd.listenAgain)
            }
        } catch (e: ActivityNotFoundException) {
            Result("Is kaam ke liye phone mein koi app nahi mili.")
        } catch (e: SecurityException) {
            Result("Mere paas permission nahi hai. Rambo app khol ke permissions de do.")
        } catch (e: Exception) {
            Result("Masla aa gaya: ${e.message ?: "unknown"}")
        }
    }

    private fun hhmm(h: Int, m: Int): String {
        val h12 = if (h % 12 == 0) 12 else h % 12
        val ampm = if (h < 12) "AM" else "PM"
        return "$h12:${"%02d".format(m)} $ampm"
    }

    private fun alarm(a: Activity, cmd: Command): Result {
        val h = cmd.i("hour", -1)
        val m = cmd.i("minute", 0)
        if (h !in 0..23 || m !in 0..59) return Result("Kitne baje ka alarm lagaun?", listenAgain = true)
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val label = cmd.s("label")
        if (label.isNotBlank()) i.putExtra(AlarmClock.EXTRA_MESSAGE, label)
        a.startActivity(i)
        return Result(cmd.reply.ifBlank { "Alarm laga diya ${hhmm(h, m)} ka." })
    }

    private fun timer(a: Activity, cmd: Command): Result {
        val secs = cmd.i("seconds", -1)
        if (secs <= 0) return Result("Kitni der ka timer lagaun?", listenAgain = true)
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, secs)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        a.startActivity(i)
        return Result(cmd.reply.ifBlank { "Timer laga diya." })
    }

    private fun openApp(a: Activity, cmd: Command): Result {
        val name = cmd.s("app")
        val app = Apps.find(a, name) ?: return Result("$name app phone mein nahi mili.")
        a.startActivity(app.intent)
        return Result(cmd.reply.ifBlank { "${app.label} khol ${G.raha(a)} hun." }, launched = true)
    }

    private fun call(a: Activity, cmd: Command): Result {
        val contact = cmd.s("contact")
        if (contact.isBlank()) return Result("Kis ko call karun?", listenAgain = true)
        val p = Contacts.find(a, contact) ?: return Result("$contact naam ka contact nahi mila.")
        val canCall = a.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val i = Intent(if (canCall) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(p.number)}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        a.startActivity(i)
        return Result(cmd.reply.ifBlank { "${p.name} ko call kar ${G.raha(a)} hun." }, launched = true)
    }

    fun isInstalled(c: Context, pkg: String): Boolean = try {
        c.packageManager.getPackageInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }
}
