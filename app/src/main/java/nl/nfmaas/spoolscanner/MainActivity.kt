package nl.nfmaas.spoolscanner

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), NfcAdapter.ReaderCallback {

    private var nfc: NfcAdapter? = null
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private lateinit var db: ColorDb
    private lateinit var status: TextView
    private lateinit var result: LinearLayout
    private lateinit var history: LinearLayout
    private lateinit var nfcButton: Button

    private val dark get() = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val fg get() = if (dark) Color.WHITE else Color.parseColor("#222222")
    private val muted get() = if (dark) Color.parseColor("#AAAAAA") else Color.parseColor("#666666")
    private val cardBg get() = if (dark) Color.parseColor("#2A2A2A") else Color.parseColor("#F3F3F3")

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = ColorDb(this)
        nfc = NfcAdapter.getDefaultAdapter(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }
        root.addView(text("Spoelscanner", 26f, bold = true))
        status = text("Houd je telefoon tegen de zijkant van een Bambu Lab-spoel (bij de chip).", 15f, color = muted)
        status.setPadding(0, dp(6), 0, dp(12))
        root.addView(status)
        nfcButton = Button(this).apply {
            text = "NFC aanzetten"
            visibility = View.GONE
            setOnClickListener { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
        }
        root.addView(nfcButton)

        result = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        root.addView(result)

        root.addView(text("Eerder gescand", 18f, bold = true).apply { setPadding(0, dp(24), 0, dp(8)) })
        history = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(history)

        setContentView(ScrollView(this).apply { addView(root) })
        renderHistory()
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val a = nfc
        when {
            a == null -> status.text = "Deze telefoon heeft geen NFC, dus kan geen spoelen scannen."
            !a.isEnabled -> {
                status.text = "NFC staat uit. Zet NFC aan om spoelen te scannen."
                nfcButton.visibility = View.VISIBLE
            }
            else -> {
                nfcButton.visibility = View.GONE
                a.enableReaderMode(
                    this, this,
                    NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                    Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 5000) }
                )
            }
        }
    }

    override fun onPause() {
        super.onPause()
        nfc?.disableReaderMode(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != NfcAdapter.ACTION_TECH_DISCOVERED) return
        val tag: Tag? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Tag>(NfcAdapter.EXTRA_TAG)
        }
        tag?.let { thread { onTagDiscovered(it) } }
    }

    // Draait op een NFC-thread
    override fun onTagDiscovered(tag: Tag) {
        // Nooit twee keer tegelijk dezelfde tag lezen (bijv. app geopend door scan + leesmodus)
        if (!busy.compareAndSet(false, true)) return
        try { readTag(tag) } finally { busy.set(false) }
    }

    private fun readTag(tag: Tag) {
        runOnUiThread { status.text = "Bezig met lezen… houd de telefoon stil." }
        try {
            val data = BambuTag.read(tag)
            val match = db.find(data)
            runOnUiThread {
                status.text = "Gelezen. Scan gerust de volgende spoel."
                showResult(data, match)
                saveHistory(data, match)
            }
        } catch (e: TagReadException) {
            runOnUiThread { status.text = e.message }
        } catch (e: Exception) {
            val where = e.stackTrace.firstOrNull { it.className.startsWith("nl.nfmaas") }
            runOnUiThread {
                status.text = "Lezen mislukt: ${e.message ?: e.javaClass.simpleName}" +
                        (where?.let { "\n(${it.fileName}:${it.lineNumber})" } ?: "")
            }
        }
    }

    // ---------- weergave ----------

    private fun text(s: String, size: Float, bold: Boolean = false, color: Int = fg) = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun parseHex(h: String): Int {
        val rgb = h.take(6)
        val a = if (h.length >= 8) h.substring(6, 8).toInt(16) else 255
        // Helemaal transparant (Clear) toch zichtbaar maken
        return Color.argb(maxOf(a, 40), rgb.substring(0, 2).toInt(16), rgb.substring(2, 4).toInt(16), rgb.substring(4, 6).toInt(16))
    }

    private fun swatch(colors: List<String>, size: Int): View = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (colors.size > 1) {
                orientation = GradientDrawable.Orientation.TL_BR
                setColors(colors.map { parseHex(it) }.toIntArray())
            } else setColor(parseHex(colors.first()))
            setStroke(dp(1), Color.parseColor("#888888"))
        }
        layoutParams = LinearLayout.LayoutParams(size, size)
    }

    private fun showResult(s: SpoolData, m: Match) {
        result.removeAllViews()
        result.visibility = View.VISIBLE
        val c = m.color
        val colors = c?.colors ?: listOfNotNull(s.colorHex, s.secondColorHex)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(cardBg) }
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(swatch(colors, dp(84)))
        val names = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, 0, 0)
        }
        names.addView(text(s.detailedType.ifEmpty { c?.type ?: s.filamentType }, 16f, bold = true, color = muted))
        names.addView(text(c?.nameEn ?: "Onbekende kleur", 26f, bold = true))
        if (c != null && c.nameNl.isNotEmpty() && !c.nameNl.equals(c.nameEn, true))
            names.addView(text(c.nameNl, 15f, color = muted))
        if (c != null) names.addView(text("Bambu-code ${c.code}", 15f).apply { setPadding(0, dp(4), 0, 0) })
        top.addView(names)
        card.addView(top)

        val rows = mutableListOf<Pair<String, String>>()
        rows += "Kleur (hex)" to listOfNotNull(s.colorHex, s.secondColorHex).joinToString(" / ") { "#" + it.take(6) }
        if (s.hotendMinC > 0) rows += "Nozzle" to "${s.hotendMinC}–${s.hotendMaxC} °C"
        if (s.bedTempC > 0) rows += "Bed" to "${s.bedTempC} °C"
        if (s.dryingTempC > 0) rows += "Drogen" to "${s.dryingTempC} °C, ${s.dryingTimeH} uur"
        if (s.weightGrams > 0) rows += "Gewicht" to "${s.weightGrams} g"
        if (s.diameterMm > 0) rows += "Diameter" to "%.2f mm".format(s.diameterMm)
        if (s.lengthM > 0) rows += "Lengte" to "± ${s.lengthM} m"
        if (s.productionDate.isNotEmpty()) rows += "Geproduceerd" to prettyDate(s.productionDate)
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(16), 0, 0) }
        for ((k, v) in rows) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(3), 0, dp(3)) }
            row.addView(text(k, 15f, color = muted).apply { layoutParams = LinearLayout.LayoutParams(dp(120), -2) })
            row.addView(text(v, 15f))
            info.addView(row)
        }
        card.addView(info)
        card.addView(text(
            "Herkend via ${m.how}  ·  ${s.materialId} ${s.variantId}  ·  UID ${s.uid}", 11f, color = muted
        ).apply { setPadding(0, dp(12), 0, 0) })
        val probs = BambuTag.lastProblems
        if (probs.isNotEmpty()) card.addView(text(
            "Leesmeldingen: " + probs.take(8).joinToString("; "), 11f, color = muted
        ).apply { setPadding(0, dp(6), 0, 0) })
        result.addView(card)
    }

    private fun prettyDate(raw: String): String {
        // formaat: jaar_maand_dag_uur_minuut
        val p = raw.split('_')
        return if (p.size >= 3) "${p[2]}-${p[1]}-${p[0]}" else raw
    }

    // ---------- geschiedenis ----------

    private val prefs get() = getSharedPreferences("history", MODE_PRIVATE)

    private fun saveHistory(s: SpoolData, m: Match) {
        val arr = JSONArray(prefs.getString("items", "[]"))
        val id = s.trayUid.ifEmpty { s.uid }
        val keep = JSONArray()
        val entry = JSONObject().apply {
            put("id", id)
            put("type", s.detailedType.ifEmpty { m.color?.type ?: s.filamentType })
            put("name", m.color?.nameEn ?: "Onbekende kleur")
            put("code", m.color?.code ?: "")
            put("colors", JSONArray(m.color?.colors ?: listOf(s.colorHex)))
            put("time", System.currentTimeMillis())
        }
        keep.put(entry)
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("id") != id && keep.length() < 100) keep.put(o)
        }
        prefs.edit().putString("items", keep.toString()).apply()
        renderHistory()
    }

    private fun renderHistory() {
        history.removeAllViews()
        val arr = JSONArray(prefs.getString("items", "[]"))
        if (arr.length() == 0) {
            history.addView(text("Nog niets gescand.", 15f, color = muted))
            return
        }
        val fmt = SimpleDateFormat("d MMM HH:mm", Locale("nl", "NL"))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val cs = o.getJSONArray("colors")
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            row.addView(swatch((0 until cs.length()).map { cs.getString(it) }, dp(32)))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
            col.addView(text("${o.getString("type")} · ${o.getString("name")}", 16f, bold = true))
            val code = o.optString("code")
            col.addView(text((if (code.isNotEmpty()) "$code  ·  " else "") + fmt.format(Date(o.getLong("time"))), 13f, color = muted))
            row.addView(col)
            history.addView(row)
        }
        history.addView(Button(this).apply {
            text = "Lijst wissen"
            setOnClickListener { prefs.edit().remove("items").apply(); renderHistory() }
        })
    }
}
