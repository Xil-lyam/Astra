package com.xillyam.astra

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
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
    private lateinit var defil: ScrollView
    private lateinit var reacteur: ReactorView
    private val handler = Handler(Looper.getMainLooper())
    private var derniereLongueur = 0
    private var dernierChangement = 0L
    private val CYAN = Color.parseColor("#00E5FF")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun bouton(texte: String, action: () -> Unit): Button = Button(this).apply {
        text = texte
        setTextColor(CYAN)
        background = GradientDrawable().apply {
            setColor(Color.parseColor("#0A1E24"))
            setStroke(dp(2), CYAN)
            cornerRadius = dp(24).toFloat()
        }
        setOnClickListener { action() }
    }

    private val rafraichir = object : Runnable {
        override fun run() {
            val txt = Journal.texte()
            val now = System.currentTimeMillis()
            if (txt.length != derniereLongueur) {
                derniereLongueur = txt.length
                dernierChangement = now
                journal.text = txt
                defil.post { defil.fullScroll(ScrollView.FOCUS_DOWN) }
            }
            reacteur.actif = Journal.actif
            reacteur.vif = Journal.actif && now - dernierChangement < 4000
            etat.text = if (Journal.actif) "EN ÉCOUTE : dis « Astra, ... »" else "ASTRA EST ARRÊTÉE"
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        val prefs = getSharedPreferences("astra", Context.MODE_PRIVATE)

        val colonne = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(20), dp(40), dp(20), dp(20))
        }
        val titre = TextView(this).apply {
            text = "A S T R A"
            textSize = 28f
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
        }
        reacteur = ReactorView(this)
        etat = TextView(this).apply {
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        cle = EditText(this).apply {
            hint = "Clé Groq"
            setHintTextColor(Color.parseColor("#3C7A86"))
            setTextColor(CYAN)
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("cle", ""))
        }
        val demarrer = bouton("DÉMARRER") {
            prefs.edit().putString("cle", cle.text.toString().trim()).apply()
            demarrerService()
        }
        val arreter = bouton("ARRÊTER") {
            stopService(Intent(this, AstraService::class.java))
        }
        val ligne = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val lp = { LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(6), dp(8), dp(6), dp(8)) } }
            addView(demarrer, lp())
            addView(arreter, lp())
        }
        journal = TextView(this).apply {
            setTextColor(Color.parseColor("#7FE9F5"))
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        defil = ScrollView(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#050F12"))
                setStroke(dp(1), Color.parseColor("#1B5560"))
                cornerRadius = dp(12).toFloat()
            }
            addView(journal)
        }

        colonne.addView(titre)
        colonne.addView(reacteur, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(260)))
        colonne.addView(etat)
        colonne.addView(cle)
        colonne.addView(ligne)
        colonne.addView(defil, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(colonne)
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
