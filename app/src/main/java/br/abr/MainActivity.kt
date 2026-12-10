package br.abr

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.*
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var equipe: EditText
    private lateinit var info: TextView
    private val sp by lazy { getSharedPreferences("cfg", Context.MODE_PRIVATE) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 48, 32, 32) }
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() }; l.addView(this) }
        l.addView(TextView(this).apply { text = "AUTO BATTLE MOBILE"; textSize = 22f })
        info = TextView(this).apply { textSize = 14f }; l.addView(info)
        l.addView(TextView(this).apply { text = "Equipe (nomes separados por virgula):" })
        equipe = EditText(this).apply { setText(sp.getString("equipe", "Cyclops, Deadpool, Black Widow")) }
        l.addView(equipe, LinearLayout.LayoutParams(MATCH_PARENT, -2))
        btn("1. Permitir sobreposicao") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        btn("2. Ativar acessibilidade (toques)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        btn("3. Importar config.json (ordens)") {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("*/*"), 7)
        }
        btn("4. Abrir botao flutuante (captura de tela)") {
            sp.edit().putString("equipe", equipe.text.toString()).apply()
            val m = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(m.createScreenCaptureIntent(), 8)
        }
        setContentView(ScrollView(this).apply { addView(l) })
        atualizar()
    }

    private fun atualizar() {
        info.text = "Sobreposicao: ${if (Settings.canDrawOverlays(this)) "OK" else "falta"}\n" +
            "Toques: ${if (TapService.ativo != null) "OK" else "falta"}\n" +
            "Ordens importadas: ${JSONObject(sp.getString("ordens", "{}")!!).length()} herois"
    }
    override fun onResume() { super.onResume(); atualizar() }

    override fun onActivityResult(rq: Int, rs: Int, d: Intent?) {
        if (rq == 7 && rs == RESULT_OK && d?.data != null) {
            try {
                val j = JSONObject(contentResolver.openInputStream(d.data!!)!!.bufferedReader().readText())
                val out = JSONObject(); val h = j.getJSONObject("herois")
                h.keys().forEach { out.put(it, h.getJSONObject(it).getJSONArray("rotacao")) }
                sp.edit().putString("ordens", out.toString())
                    .putString("equipe", j.optJSONArray("equipe")?.let { a -> (0 until a.length()).joinToString(", ") { a.getString(it) } } ?: "")
                    .apply()
                equipe.setText(sp.getString("equipe", ""))
                Toast.makeText(this, "Importado", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) { Toast.makeText(this, "Arquivo invalido", Toast.LENGTH_LONG).show() }
            atualizar()
        }
        if (rq == 8 && rs == RESULT_OK && d != null) {
            startForegroundService(Intent(this, BotService::class.java).putExtra("rc", rs).putExtra("data", d))
            moveTaskToBack(true)
        }
    }
}
