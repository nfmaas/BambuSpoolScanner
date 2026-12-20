package nl.nfmaas.spoolscanner

import android.content.Context
import org.json.JSONArray

/** Eén kleur uit de officiële Bambu Studio-kleurenlijst. */
data class FilamentColor(
    val code: String,        // bijv. 10300
    val filaId: String,      // bijv. GFA00
    val colorCode: String,   // bijv. A0
    val type: String,        // bijv. PLA Basic
    val nameEn: String,
    val nameNl: String,
    val colors: List<String>, // RRGGBBAA
)

data class Match(val color: FilamentColor?, val how: String)

class ColorDb(context: Context) {
    val all: List<FilamentColor>

    init {
        val txt = context.assets.open("colors.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(txt)
        all = (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val cs = o.getJSONArray("colors")
            FilamentColor(
                code = o.getString("code"), filaId = o.getString("id"), colorCode = o.getString("cc"),
                type = o.getString("type"), nameEn = o.getString("en"), nameNl = o.getString("nl"),
                colors = (0 until cs.length()).map { cs.getString(it).uppercase() },
            )
        }
    }

    fun find(s: SpoolData): Match {
        val sameMaterial = all.filter { it.filaId.equals(s.materialId, true) }
            .ifEmpty { all.filter { it.type.equals(s.detailedType, true) } }

        // 1. Exacte match op variant-ID (bijv. "A00-A0" -> kleurcode A0)
        val parts = s.variantId.split('-').map { it.trim().uppercase() }
        sameMaterial.firstOrNull { it.colorCode.uppercase() in parts }?.let {
            return Match(it, "variant-ID ${s.variantId}")
        }

        // 2. Zelfde materiaal, zelfde hexkleur
        val rgb = s.colorHex.take(6)
        sameMaterial.firstOrNull { c -> c.colors.first().take(6) == rgb &&
                (s.secondColorHex == null || c.colors.size > 1) }?.let {
            return Match(it, "hexkleur #$rgb")
        }

        // 3. Zelfde hexkleur, ander/onbekend materiaal
        all.firstOrNull { it.colors.first().take(6) == rgb }?.let {
            return Match(it, "hexkleur (ander type)")
        }

        // 4. Dichtstbijzijnde kleur binnen hetzelfde materiaal
        val pool = sameMaterial.ifEmpty { all }
        val nearest = pool.minByOrNull { dist(it.colors.first(), s.colorHex) }
        return if (nearest != null && dist(nearest.colors.first(), s.colorHex) < 40.0)
            Match(nearest, "dichtstbijzijnde kleur") else Match(null, "onbekend")
    }

    private fun dist(a: String, b: String): Double {
        fun c(h: String, i: Int) = h.substring(i, i + 2).toInt(16).toDouble()
        val dr = c(a, 0) - c(b, 0); val dg = c(a, 2) - c(b, 2); val db = c(a, 4) - c(b, 4)
        return Math.sqrt(dr * dr + dg * dg + db * db)
    }
}
