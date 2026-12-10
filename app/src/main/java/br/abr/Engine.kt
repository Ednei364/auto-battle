package br.abr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import org.json.JSONObject

data class Skill(val slot: Int, val nome: String, val tipo: String, val energia: Double,
                 val recarga: Int, val recIni: Int, val dano: Double, val buff: Boolean)

class GameData(ctx: Context) {
    private val herois: JSONObject =
        JSONObject(ctx.assets.open("dados_jogo.json").bufferedReader().readText()).getJSONObject("herois")

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun dist(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length)
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        return d[a.length][b.length]
    }

    /** Acha o heroi mesmo com erro de digitacao (ex.: deadpol -> Deadpool). */
    fun skills(nome: String): List<Skill> {
        val n = norm(nome)
        var melhor: String? = null; var md = 3
        for (k in herois.keys()) {
            val nomes = herois.getJSONObject(k).optJSONArray("nomes")
            val todos = mutableListOf(k); if (nomes != null) for (i in 0 until nomes.length()) todos += nomes.getString(i)
            for (t in todos) { val d = dist(n, norm(t)); if (d < md) { md = d; melhor = k } }
        }
        val h = herois.optJSONObject(melhor ?: return emptyList()) ?: return emptyList()
        val hb = h.getJSONObject("habilidades")
        return hb.keys().asSequence().map { it.toInt() }.sorted().map { i ->
            val s = hb.getJSONObject(i.toString())
            val tags = s.optJSONArray("efeitos")?.toString() ?: ""
            Skill(i, s.optString("nome"), s.optString("tipo", "unico"), s.optDouble("energia", 0.0),
                s.optInt("recarga"), s.optInt("recarga_inicial"), s.optDouble("dano", 0.0),
                s.optString("tipo") in listOf("proprio", "time", "aliado") || ("\"buff\"" in tags && s.optDouble("dano") == 0.0))
        }.toList()
    }
}

/** Escolhe a habilidade do turno: segue a sua rotacao; se nao der, usa nota pelos dados do jogo. */
class HeroBrain(val nome: String, val skills: List<Skill>, val rot: List<Int>) {
    private val cd = mutableMapOf<Int, Int>()
    private val usada = mutableMapOf<Int, Int>()
    private val falhou = mutableSetOf<Int>()
    private var idx = 0
    private var pos = -1
    var turno = 0

    fun novoTurno() { turno++; falhou.clear(); cd.keys.toList().forEach { cd[it] = maxOf(0, (cd[it] ?: 0) - 1) } }
    private fun livre(slot: Int) = slot !in falhou && (cd[slot] ?: 0) == 0 && skills.any { it.slot == slot }

    fun escolher(inimigos: Int = 2): Skill? {
        pos = -1
        for (k in rot.indices) {
            val p = (idx + k) % rot.size
            if (livre(rot[p])) { pos = p; return skills.first { it.slot == rot[p] } }
        }
        val cand = skills.filter { livre(it.slot) }
        fun nota(s: Skill) = when {
            s.buff -> if (turno - (usada[s.slot] ?: -99) > 3) 40.0 else 0.0
            s.tipo == "todos" -> s.dano * 100 * inimigos
            else -> s.dano * 100
        } - s.energia * 20
        return cand.maxByOrNull { nota(it) }
    }
    fun deuCerto(s: Skill) { cd[s.slot] = s.recarga; usada[s.slot] = turno; if (pos >= 0) idx = (pos + 1) % rot.size }
    fun deuErrado(s: Skill) { falhou += s.slot }
}

/** Assinatura 8x8 (cinza) de um bloco 64x64; a imagem da tela e normalizada para 1080 de largura. */
object Sig {
    const val R = 32
    fun bloco(px: IntArray): IntArray {
        val out = IntArray(64)
        for (cy in 0 until 8) for (cx in 0 until 8) {
            var t = 0
            for (y in 0 until 8) for (x in 0 until 8) {
                val p = px[(cy * 8 + y) * 64 + cx * 8 + x]
                t += (Color.red(p) + Color.green(p) + Color.blue(p)) / 3
            }
            out[cy * 8 + cx] = t / 64
        }
        return out
    }
    fun de(b: Bitmap, cx: Int, cy: Int): IntArray {
        val x0 = (cx - R).coerceIn(0, b.width - 2 * R); val y0 = (cy - R).coerceIn(0, b.height - 2 * R)
        val px = IntArray(64 * 64); b.getPixels(px, 0, 64, x0, y0, 64, 64); return bloco(px)
    }
    /** Retrato do heroi: bloco 32x32 em 4x4 celulas (painel inferior esquerdo, fixo na sua vez). */
    fun retrato(b: Bitmap, cx: Int, cy: Int): IntArray {
        val x0 = (cx - 16).coerceIn(0, b.width - 32); val y0 = (cy - 16).coerceIn(0, b.height - 32)
        val px = IntArray(32 * 32); b.getPixels(px, 0, 32, x0, y0, 32, 32)
        val out = IntArray(16)
        for (cy2 in 0 until 4) for (cx2 in 0 until 4) {
            var t = 0
            for (y in 0 until 8) for (x in 0 until 8) { val p = px[(cy2 * 8 + y) * 32 + cx2 * 8 + x]; t += (Color.red(p) + Color.green(p) + Color.blue(p)) / 3 }
            out[cy2 * 4 + cx2] = t / 64
        }
        return out
    }
    fun doModelo(b: Bitmap): IntArray { val px = IntArray(64 * 64); b.getPixels(px, 0, 64, 0, 0, 64, 64); return bloco(px) }
    fun dif(a: IntArray, b: IntArray) = a.indices.sumOf { kotlin.math.abs(a[it] - b[it]) } / a.size
}
