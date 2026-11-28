package com.xillyam.astra

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("astra", Context.MODE_PRIVATE)

        val colonne = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 48)
        }
        val titre = TextView(this).apply {
            text = "Astra"
            textSize = 34f
        }
        val info = TextView(this).apply {
            text = "Colle ta clé Groq puis enregistre."
            setPadding(0, 24, 0, 24)
        }
        val cle = EditText(this).apply {
            hint = "Clé Groq"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("cle", ""))
        }
        val bouton = Button(this).apply {
            text = "Enregistrer"
            setOnClickListener {
                prefs.edit().putString("cle", cle.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "Clé enregistrée", Toast.LENGTH_SHORT).show()
            }
        }

        colonne.addView(titre)
        colonne.addView(info)
        colonne.addView(cle)
        colonne.addView(bouton)
        setContentView(colonne)
    }
}
