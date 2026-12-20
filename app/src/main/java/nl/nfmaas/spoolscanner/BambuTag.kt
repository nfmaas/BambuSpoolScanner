package nl.nfmaas.spoolscanner

import android.nfc.Tag
import android.nfc.tech.MifareClassic
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Gegevens die van een Bambu Lab filament-tag gelezen zijn. */
data class SpoolData(
    val uid: String,
    val variantId: String,
    val materialId: String,
    val filamentType: String,
    val detailedType: String,
    val colorHex: String,          // RRGGBBAA
    val secondColorHex: String?,   // RRGGBBAA, bij meerkleurig filament
    val colorCount: Int,
    val weightGrams: Int,
    val diameterMm: Float,
    val dryingTempC: Int,
    val dryingTimeH: Int,
    val bedTempC: Int,
    val hotendMaxC: Int,
    val hotendMinC: Int,
    val trayUid: String,
    val productionDate: String,
    val lengthM: Int,
)

class TagReadException(message: String) : Exception(message)

object BambuTag {
    // Openbaar bekende master-sleutel (Bambu Research Group, RFID-Tag-Guide)
    private val MASTER = byteArrayOf(
        0x9a.toByte(), 0x75, 0x9c.toByte(), 0xf2.toByte(), 0xc4.toByte(), 0xf7.toByte(), 0xca.toByte(), 0xff.toByte(),
        0x22, 0x2c, 0xb9.toByte(), 0x76, 0x9b.toByte(), 0x41, 0xbc.toByte(), 0x96.toByte()
    )
    private val INFO = "RFID-A\u0000".toByteArray(Charsets.US_ASCII)

    /** HKDF-SHA256(salt = master, ikm = uid, info = "RFID-A\0") -> 16 sleutels van 6 bytes. */
    fun deriveKeys(uid: ByteArray): List<ByteArray> {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(MASTER, "HmacSHA256"))
        val prk = mac.doFinal(uid)
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val out = ByteArray(6 * 16)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < out.size) {
            mac.update(t)
            mac.update(INFO)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val n = minOf(t.size, out.size - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            counter++
        }
        return (0 until 16).map { out.copyOfRange(it * 6, it * 6 + 6) }
    }

    /** Meldingen van de laatste scan (voor foutzoeken). */
    var lastProblems: List<String> = emptyList()
        private set

    private fun auth(mfc: MifareClassic, sector: Int, key: ByteArray): Boolean =
        try { mfc.authenticateSectorWithKeyA(sector, key) } catch (e: IOException) { false }

    fun read(tag: Tag): SpoolData {
        val mfc = MifareClassic.get(tag)
            ?: throw TagReadException(
                "Deze telefoon kan geen MIFARE Classic-tags lezen (of dit is geen Bambu Lab-tag)."
            )
        val uid = tag.id
        val keys = deriveKeys(uid)
        val blocks = HashMap<Int, ByteArray>()
        val problems = mutableListOf<String>()
        try {
            mfc.connect()
            mfc.timeout = 3000
            for (sector in 0..4) {
                if (!auth(mfc, sector, keys[sector])) {
                    if (sector == 0) throw TagReadException(
                        "Deze tag laat zich niet openen met de Bambu-sleutels. Is het een Bambu Lab-spoel?"
                    )
                    problems += "sector $sector: inloggen mislukt"
                    continue
                }
                val first = mfc.sectorToBlock(sector)
                for (i in 0 until 3) {
                    val blk = first + i
                    var data: ByteArray? = null
                    // Sommige telefoons geven af en toe een kort/fout antwoord: opnieuw inloggen en nog eens proberen
                    for (attempt in 0 until 3) {
                        val r = try { mfc.readBlock(blk) } catch (e: IOException) { null }
                        if (r != null && r.size >= 16) { data = r.copyOf(16); break }
                        problems += "blok $blk poging ${attempt + 1}: " +
                                (r?.joinToString("") { "%02X".format(it) }?.let { "${r.size} bytes ($it)" } ?: "geen antwoord")
                        if (!mfc.isConnected) try { mfc.connect() } catch (_: IOException) {}
                        auth(mfc, sector, keys[sector])
                    }
                    if (data != null) blocks[blk] = data
                }
            }
        } catch (e: IOException) {
            throw TagReadException("Verbinding met de tag verbroken. Houd de telefoon stil tegen de spoel en probeer opnieuw.")
        } finally {
            try { mfc.close() } catch (_: IOException) {}
        }
        lastProblems = problems
        if (blocks[1] == null && blocks[4] == null && blocks[5] == null) throw TagReadException(
            "De tag gaf geen bruikbare gegevens terug. Houd de telefoon stil tegen de spoel en probeer opnieuw.\n\n" +
                    "Details: " + problems.take(6).joinToString("; ")
        )
        return parse(uid, blocks)
    }

    private fun str(b: ByteArray?, from: Int = 0, to: Int = 16): String {
        if (b == null) return ""
        return String(b.copyOfRange(from, to), Charsets.US_ASCII).trim { it <= ' ' || it == '\u0000' }
    }

    private fun u16(b: ByteArray?, off: Int): Int =
        if (b == null) 0 else (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun f32(b: ByteArray?, off: Int): Float =
        if (b == null) 0f else ByteBuffer.wrap(b, off, 4).order(ByteOrder.LITTLE_ENDIAN).float

    private fun hex(b: ByteArray, from: Int, to: Int) =
        b.copyOfRange(from, to).joinToString("") { "%02X".format(it) }

    fun parse(uid: ByteArray, blocks: Map<Int, ByteArray>): SpoolData {
        val b1 = blocks[1]; val b5 = blocks[5]; val b6 = blocks[6]; val b16 = blocks[16]
        val color = if (b5 != null) hex(b5, 0, 4) else "00000000"
        var second: String? = null
        var count = 1
        if (b16 != null && u16(b16, 0) == 2) {
            count = u16(b16, 2)
            // tweede kleur staat er omgekeerd in (ABGR)
            if (count > 1) second = hex(b16.copyOfRange(4, 8).reversedArray(), 0, 4)
        }
        return SpoolData(
            uid = uid.joinToString("") { "%02X".format(it) },
            variantId = str(b1, 0, 8),
            materialId = str(b1, 8, 16),
            filamentType = str(blocks[2]),
            detailedType = str(blocks[4]),
            colorHex = color,
            secondColorHex = second,
            colorCount = count,
            weightGrams = u16(b5, 4),
            diameterMm = f32(b5, 8),
            dryingTempC = u16(b6, 0),
            dryingTimeH = u16(b6, 2),
            bedTempC = u16(b6, 6),
            hotendMaxC = u16(b6, 8),
            hotendMinC = u16(b6, 10),
            trayUid = blocks[9]?.let { hex(it, 0, 16) } ?: "",
            productionDate = str(blocks[12]),
            lengthM = u16(blocks[14], 4),
        )
    }
}
