package com.zuii.rambo

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract

data class Person(val name: String, val number: String)

/** Looks up a contact by name ("Billa") in the phone's contacts. */
object Contacts {
    fun find(c: Context, name: String): Person? {
        if (c.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            throw SecurityException("no contacts permission")
        }
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        var best: Person? = null
        var bestScore = 0
        c.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null, null
        )?.use { cur ->
            while (cur.moveToNext()) {
                val n = cur.getString(0) ?: continue
                val num = cur.getString(1) ?: continue
                val s = Fuzzy.score(name, n)
                if (s > bestScore) {
                    bestScore = s; best = Person(n, num)
                }
            }
        }
        return if (bestScore >= 55) best else null
    }

    /** 0300-1234567 -> 923001234567 (WhatsApp wants country code, no + or 0). */
    fun toWhatsAppNumber(raw: String, countryCode: String): String {
        val trimmed = raw.trim()
        val digits = trimmed.filter { it.isDigit() }
        return when {
            trimmed.startsWith("+") -> digits
            digits.startsWith("00") -> digits.drop(2)
            digits.startsWith("0") -> countryCode + digits.drop(1)
            digits.length <= 10 -> countryCode + digits
            else -> digits
        }
    }
}
