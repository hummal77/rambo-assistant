package com.zuii.rambo

import android.app.Activity
import android.content.Intent
import android.net.Uri

/** "Billa ko msg bhejo k main aaj nahi aa raha" -> opens Billa's chat, types it, presses Send. */
object WhatsApp {
    fun send(a: Activity, contact: String, message: String, aiReply: String = ""): Result {
        if (contact.isBlank()) return Result("Kis ko message bhejun?", listenAgain = true)
        if (message.isBlank()) return Result("$contact ko kya likhun?", listenAgain = true)

        val p = Contacts.find(a, contact) ?: return Result("$contact naam ka contact nahi mila.")
        val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { Actions.isInstalled(a, it) }
            ?: return Result("Phone mein WhatsApp install nahi hai.")

        val number = Contacts.toWhatsAppNumber(p.number, Prefs.countryCode(a))
        val uri = Uri.parse("https://api.whatsapp.com/send?phone=$number&text=" + Uri.encode(message))
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val auto = RamboAccessibility.isEnabled(a)
        if (auto) RamboAccessibility.armSend()
        a.startActivity(intent)

        return if (auto) {
            Result(aiReply.ifBlank { "${p.name} ko bhej diya: $message" }, launched = true)
        } else {
            Result("${p.name} ki chat khol di, message likh diya hai. Bas Send daba do.", launched = true)
        }
    }
}
