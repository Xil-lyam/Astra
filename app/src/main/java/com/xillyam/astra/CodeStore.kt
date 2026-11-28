package com.xillyam.astra

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Stocke le code PIN chiffré (AES256, clé dans le Keystore Android). */
object CodeStore {

    private fun prefs(ctx: Context): SharedPreferences {
        val key = MasterKey.Builder(ctx.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            ctx.applicationContext,
            "astra_secret",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun save(ctx: Context, pin: String) {
        prefs(ctx).edit().putString("pin", pin).apply()
    }

    fun get(ctx: Context): String? = try {
        prefs(ctx).getString("pin", null)
    } catch (e: Exception) {
        null
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove("pin").apply()
    }
}
