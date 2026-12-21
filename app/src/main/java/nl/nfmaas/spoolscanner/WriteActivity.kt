package nl.nfmaas.spoolscanner

import android.graphics.Color
import android.graphics.Typeface
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Scherm om een lege/ontgrendelde Bambu-tag te herschrijven naar tekst en/of een URL. */
class WriteActivity : AppCompatActivity(), NfcAdapter.ReaderCallback {

    private var nfc: NfcAdapter? = null
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)
    private var armed = false
    private lateinit var status: TextView
    private lateinit var textField: EditText
    private lateinit var urlField: EditText
    private lateinit var armButton: Button

    private val dark get() = (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val fg get() = if (dark) Color.WHITE else Color.parseColor("#222222")
    private val muted get() = if (dark) Color.parseColor("#AAAAAA") else Color.parseColor("#666666")
    private val fieldBg get() = if (dark) Color.parseColor("#2A2A2A") else Color.parseColor("#F3F3F3")
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfc = NfcAdapter.getDefaultAdapter(this)
        title = "Tag beschrijven"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }
        root.addView(label("Tag beschrijven", 24f, bold = true))
        root.addView(label(
            "Herschrijft een LEGE Bambu-spoeltag naar een gewone NFC-tag met je eigen tekst en/of link. " +
            "Let op: de oorspronkelijke Bambu-gegevens worden gewist en de spoel wordt daarna niet meer door de AMS herkend.",
            14f, color = muted
        ).apply { setPadding(0, dp(8), 0, dp(20)) })

        root.addView(label("Tekst", 15f, bold = true))
        textField = field("bijv. PLA Zwart – navulling", single = false)
        root.addView(textField)

        root.addView(label("URL (optioneel)", 15f, bold = true).apply { setPadding(0, dp(16), 0, 0) })
        urlField = field("bijv. https://spechtfablab.nl", single = true).apply {
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(urlField)

        armButton = Button(this).apply {
            text = "Klaarzetten om te schrijven"
            setOnClickListener { toggleArm() }
        }
        root.addView(armButton.apply { (layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(20) })

        status = label("Vul tekst en/of een URL in en zet het schrijven klaar.", 15f, color = muted)
        status.setPadding(0, dp(16), 0, 0)
        root.addView(status)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun toggleArm() {
        if (armed) { armed = false; armButton.text = "Klaarzetten om te schrijven"; status.text = "Gestopt."; return }
        try {
            BambuWriter.buildMessage(textField.text.toString(), urlField.text.toString())
        } catch (e: TagWriteException) { status.text = e.message; return }
        armed = true
        armButton.text = "Stoppen"
        status.text = "Klaar. Houd de telefoon tegen een lege spoeltag om te schrijven."
    }

    override fun onResume() {
        super.onResume()
        val a = nfc
        if (a == null) { status.text = "Deze telefoon heeft geen NFC."; return }
        a.enableReaderMode(
            this, this,
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 5000) }
        )
    }

    override fun onPause() { super.onPause(); nfc?.disableReaderMode(this) }

    override fun onTagDiscovered(tag: Tag) {
        if (!armed) return
        if (!busy.compareAndSet(false, true)) return
        try {
            val msg: NdefMessage = BambuWriter.buildMessage(textField.text.toString(), urlField.text.toString())
            runOnUiThread { status.text = "Bezig met schrijven… houd de telefoon stil." }
            val n = BambuWriter.write(tag, msg)
            runOnUiThread {
                armed = false
                armButton.text = "Klaarzetten om te schrijven"
                val extra = BambuWriter.lastProblems.takeIf { it.isNotEmpty() }
                    ?.let { "\n(" + it.take(4).joinToString("; ") + ")" } ?: ""
                status.text = "Klaar — tag beschreven ($n sectoren). Scan de tag met een gewone NFC-app om te controleren.$extra"
            }
        } catch (e: TagWriteException) {
            runOnUiThread { status.text = e.message }
        } catch (e: Exception) {
            runOnUiThread { status.text = "Schrijven mislukt: ${e.message ?: e.javaClass.simpleName}" }
        } finally { busy.set(false) }
    }

    private fun label(s: String, size: Float, bold: Boolean = false, color: Int = fg) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun field(hint: String, single: Boolean) = EditText(this).apply {
        this.hint = hint
        setTextColor(fg); setHintTextColor(muted)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(12).toFloat(); setColor(fieldBg)
        }
        if (single) { isSingleLine = true } else { setLines(2); gravity = Gravity.TOP }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }
    }
}
