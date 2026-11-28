package com.xillyam.astra

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var cle: EditText
    private lateinit var etat: TextView
    private lateinit var journal: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val rafraichir = object : Runnable {
        override fun run() {
            etat.text = if (Journal.actif) "Astra écoute : dis « Astra, ... »" else "Astra est arrêtée"
            journal.text = Journal.texte()
            handler.postDelayed(this, 1000)
        }
    }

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
        cle = EditText(this).apply {
            hint = "Clé Groq"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("cle", ""))
        }
        etat = TextView(this).apply { setPadding(0, 24, 0, 24) }
        val demarrer = Button(this).apply {
            text = "Démarrer"
            setOnClickListener {
                prefs.edit().putString("cle", cle.text.toString().trim()).apply()
                demarrerService()
            }
        }
        val arreter = Button(this).apply {
            text = "Arrêter"
            setOnClickListener { stopService(Intent(this@MainActivity, AstraService::class.java)) }
        }
        journal = TextView(this).apply {
            textSize = 14f
            setPadding(0, 24, 0, 0)
        }

        colonne.addView(titre)
        colonne.addView(cle)
        colonne.addView(etat)
        colonne.addView(demarrer)
        colonne.addView(arreter)
        colonne.addView(journal)
        setContentView(ScrollView(this).apply { addView(colonne) })
    }

    override fun onResume() {
        super.onResume()
        handler.post(rafraichir)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(rafraichir)
    }

    private fun demarrerService() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val manquantes = perms.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (manquantes.isNotEmpty()) {
            requestPermissions(manquantes.toTypedArray(), 1)
            return
        }
        lancer()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            lancer()
        } else {
            Toast.makeText(this, "Le micro est nécessaire", Toast.LENGTH_LONG).show()
        }
    }

    private fun lancer() {
        startForegroundService(Intent(this, AstraService::class.java))
    }
}
