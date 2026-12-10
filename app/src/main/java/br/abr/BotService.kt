package br.abr

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

class BotService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var painel: LinearLayout
    private lateinit var txt: TextView
    private var proj: MediaProjection? = null
    private var reader: ImageReader? = null
    private var W = 0; private var H = 0
    @Volatile private var rodando = false
    private var topo = -1; private var altura = 0
    private lateinit var dados: GameData
    private val sp by lazy { getSharedPreferences("cfg", Context.MODE_PRIVATE) }
    private val tpl = mutableMapOf<String, IntArray>()
    private val herois = mutableMapOf<String, Pair<IntArray, HeroBrain>>()   // nome -> (assinatura do retrato, cerebro)
    private var emTurno = false
    private var registrar: String? = null
    private var vd: android.hardware.display.VirtualDisplay? = null

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent, f: Int, id: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("abr", "Auto Battle", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "abr").setContentTitle("Auto Battle Mobile").setSmallIcon(android.R.drawable.ic_media_play).build(),
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        proj = mpm.getMediaProjection(i.getIntExtra("rc", 0), i.getParcelableExtra<Intent>("data")!!)
        proj!!.registerCallback(object : MediaProjection.Callback() { override fun onStop() { parar(); stopSelf() } }, null)
        val b = getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        W = b.width(); H = b.height()
        reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2)
        vd = proj!!.createVirtualDisplay("abr", W, H, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)
        dados = GameData(this)
        for (n in listOf("vez", "continuar", "enviar"))
            tpl[n] = Sig.doModelo(BitmapFactory.decodeStream(assets.open("tpl/$n.png")))
        carregarHerois()
        painelFlutuante()
        return START_NOT_STICKY
    }

    // ---------- equipe ----------
    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    private fun equipe() = sp.getString("equipe", "")!!.split(",").map { it.trim() }.filter { it.isNotEmpty() }
    private fun rotacao(nome: String): List<Int> {
        val o = JSONObject(sp.getString("ordens", "{}")!!)
        val k = o.keys().asSequence().firstOrNull { norm(it) == norm(nome) } ?: return emptyList()
        val a = o.getJSONArray(k); return (0 until a.length()).map { a.getInt(it) }
    }
    private fun cerebro(nome: String) = HeroBrain(nome, dados.skills(nome), rotacao(nome))
    private fun carregarHerois() {
        val j = JSONObject(sp.getString("retratos", "{}")!!)
        j.keys().forEach { n ->
            val a = j.getJSONArray(n); herois[n] = IntArray(a.length()) { a.getInt(it) } to cerebro(n)
        }
    }
    private fun salvarHerois() {
        val j = JSONObject(); herois.forEach { (n, p) -> j.put(n, JSONArray(p.first.toList())) }
        sp.edit().putString("retratos", j.toString()).apply()
    }

    // ---------- captura ----------
    private fun ajustarTamanho() {
        val p = android.graphics.Point()
        @Suppress("DEPRECATION") getSystemService(DisplayManager::class.java).getDisplay(0).getRealSize(p)
        if (p.x == W && p.y == H) return
        W = p.x; H = p.y; topo = -1
        reader?.close(); reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2)
        vd?.resize(W, H, resources.displayMetrics.densityDpi); vd?.surface = reader!!.surface
        Thread.sleep(400)
    }
    private fun frame(): Bitmap? {
        ajustarTamanho()
        val img = reader?.acquireLatestImage() ?: return null
        try {
            val p = img.planes[0]; val rs = p.rowStride / p.pixelStride
            val bmp = Bitmap.createBitmap(rs, H, Bitmap.Config.ARGB_8888); bmp.copyPixelsFromBuffer(p.buffer)
            return Bitmap.createBitmap(bmp, 0, 0, W, H)
        } finally { img.close() }
    }
    /** Acha a faixa do jogo (resto da tela e preto) e normaliza para 1080 de largura. */
    private fun faixa(f: Bitmap): Bitmap? {
        if (topo < 0) {
            var t = -1; var bt = -1
            val px = IntArray(1)
            for (y in 0 until H step 4) {
                var claro = false
                for (x in 20 until W step W / 24) { f.getPixels(px, 0, 1, x, y, 1, 1); val p = px[0]
                    if ((Color.red(p) + Color.green(p) + Color.blue(p)) / 3 > 25) { claro = true; break } }
                if (claro) { if (t < 0) t = y; bt = y }
            }
            if (t < 0 || bt - t < 100) return null
            topo = t; altura = bt - t + 1
        }
        val c = Bitmap.createBitmap(f, 0, topo, W, minOf(altura, H - topo))
        return if (W == 1080) c else Bitmap.createScaledBitmap(c, 1080, c.height * 1080 / W, true)
    }
    private fun tocar(bx: Int, by: Int) {
        val k = W / 1080f
        TapService.ativo?.tocar(bx * k, topo + by * k)
    }
    private fun casa(b: Bitmap, nome: String, x: Int, y: Int, lim: Int) = Sig.dif(Sig.de(b, x, y), tpl[nome]!!) < lim
    private fun suaVez(b: Bitmap) = casa(b, "vez", Layout.VEZ_X, Layout.BARRA_Y, Layout.LIM_VEZ)
    private fun agora(): Bitmap? = frame()?.let { faixa(it) }

    // ---------- loop ----------
    private fun loop() {
        Thread.sleep(1500)
        while (rodando) {
            val b = agora()
            if (b == null) { topo = -1; Thread.sleep(500); continue }
            when {
                suaVez(b) -> turno(b)
                casa(b, "continuar", Layout.CONTINUAR_X, Layout.CONTINUAR_Y, Layout.LIM_TELA) -> { st("Continuar"); tocar(Layout.CONTINUAR_X, Layout.CONTINUAR_Y); emTurno = false; Thread.sleep(2000) }
                casa(b, "enviar", Layout.ENVIAR_X, Layout.ENVIAR_Y, Layout.LIM_TELA) -> { st("Enviar"); tocar(Layout.ENVIAR_X, Layout.ENVIAR_Y); Thread.sleep(2500) }
                else -> { emTurno = false; st("Vendo a tela... vez=${Sig.dif(Sig.de(b, Layout.VEZ_X, Layout.BARRA_Y), tpl["vez"]!!)} (precisa <${Layout.LIM_VEZ}) faixa=${b.width}x${b.height}"); Thread.sleep(600) }
            }
        }
    }

    private fun turno(b: Bitmap) {
        val sg = Sig.retrato(b, Layout.HEROI_X, Layout.HEROI_Y)
        registrar?.let { n -> herois[n] = sg to cerebro(n); salvarHerois(); registrar = null; st("Registrado: $n") }
        val h = herois.values.minByOrNull { Sig.dif(it.first, sg) }
        if (h == null || Sig.dif(h.first, sg) > Layout.LIM_HEROI) { st("Heroi nao registrado: toque REG"); Thread.sleep(1200); return }
        val cer = h.second
        if (!emTurno) { cer.novoTurno(); emTurno = true }
        val s = cer.escolher()
        if (s == null) {
            st("${cer.nome}: recarregar"); tocar(Layout.RECARGA_X, Layout.BARRA_Y); Thread.sleep(1800)
            agora()?.let { if (!suaVez(it)) emTurno = false } ; return
        }
        st("${cer.nome}: ${s.nome}")
        if (jogar(s)) { cer.deuCerto(s); emTurno = false } else cer.deuErrado(s)
    }

    private fun jogar(s: Skill): Boolean {
        val x = Layout.skillX[(s.slot - 1).coerceIn(0, 3)]
        tocar(x, Layout.BARRA_Y); Thread.sleep(500)
        if (s.tipo == "proprio" || s.tipo == "time") {
            tocar(x, Layout.BARRA_Y); Thread.sleep(1500); return agora()?.let { !suaVez(it) } ?: true
        }
        for ((ax, ay) in Layout.alvos) {
            tocar(ax, ay); Thread.sleep(1500)
            if (agora()?.let { !suaVez(it) } == true) return true
        }
        return false
    }

    // ---------- painel flutuante ----------
    private fun st(t: String) { painel.post { txt.text = t } }
    private fun parar() { rodando = false }
    private fun painelFlutuante() {
        wm = getSystemService(WindowManager::class.java)
        painel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xAA000000.toInt()); setPadding(8, 8, 8, 8) }
        txt = TextView(this).apply { setTextColor(Color.WHITE); text = "Parado"; textSize = 12f }
        painel.addView(txt)
        val l = LinearLayout(this)
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() }; l.addView(this) }
        btn("▶") { if (!rodando) { rodando = true; Thread { loop() }.start(); st("Jogando...") } }
        btn("■") { parar(); st("Parado") }
        btn("REG") { menuRegistro() }
        btn("✕") { parar(); stopSelf() }
        painel.addView(l)
        wm.addView(painel, WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP or Gravity.START; y = 80 })
    }
    private fun menuRegistro() {
        val m = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xEE000000.toInt()); setPadding(8, 8, 8, 8) }
        m.addView(TextView(this).apply { setTextColor(Color.WHITE); text = "Na vez de qual heroi?" })
        equipe().forEach { n -> m.addView(Button(this).apply { text = n; setOnClickListener { registrar = n; wm.removeView(m); st("Aguardando a vez de $n") } }) }
        wm.addView(m, WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL, PixelFormat.TRANSLUCENT).apply { gravity = Gravity.CENTER })
    }

    override fun onDestroy() { parar(); try { wm.removeView(painel) } catch (_: Exception) {}; proj?.stop(); super.onDestroy() }
}
