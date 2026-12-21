package nl.nfmaas.spoolscanner

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.tech.MifareClassic
import java.io.IOException

/**
 * Herschrijft een (lege) Bambu Lab-spoeltag naar een gewone NDEF-tag met tekst en/of URL.
 *
 * De tag is een MIFARE Classic 1K. Bambu zet de datablokken op alleen-lezen, dus voor het
 * herschrijven worden de sectorsleutels en toegangsbits teruggezet naar de standaard
 * NFC-Forum/NDEF-waarden (MAD in sector 0, NDEF-data in sector 1 t/m 15). Daarna is het een
 * normale NDEF-tag: elke telefoon (ook iPhone leest NDEF, al leest hij Bambu zelf niet) opent
 * de inhoud. De oorspronkelijke, gesigneerde Bambu-gegevens zijn daarmee weg; de AMS herkent
 * de spoel niet meer. Dat is onomkeerbaar voor Bambu-gebruik.
 */
class TagWriteException(message: String) : Exception(message)

object BambuWriter {

    // Standaard NFC-Forum-sleutels voor MIFARE Classic als NDEF-tag.
    private val KEY_MAD  = byteArrayOf(0xA0.toByte(),0xA1.toByte(),0xA2.toByte(),0xA3.toByte(),0xA4.toByte(),0xA5.toByte())
    private val KEY_NDEF = byteArrayOf(0xD3.toByte(),0xF7.toByte(),0xD3.toByte(),0xF7.toByte(),0xD3.toByte(),0xF7.toByte())
    private val KEY_DEF  = ByteArray(6) { 0xFF.toByte() }

    // Sector-trailer (16 bytes): KeyA | access(3) | GPB(1) | KeyB.
    private fun madTrailer()  = KEY_MAD  + byteArrayOf(0x78,0x77,0x88.toByte(),0xC1.toByte()) + KEY_DEF
    private fun dataTrailer() = KEY_NDEF + byteArrayOf(0x7F,0x07,0x88.toByte(),0x40) + KEY_DEF

    var lastProblems: List<String> = emptyList(); private set

    /** Bouwt het NDEF-bericht uit vrije tekst en/of een URL. Minstens één van beide is verplicht. */
    fun buildMessage(text: String, url: String): NdefMessage {
        val records = mutableListOf<NdefRecord>()
        if (url.isNotBlank()) records += NdefRecord.createUri(url.trim())
        if (text.isNotBlank()) records += NdefRecord.createTextRecord("nl", text.trim())
        if (records.isEmpty()) throw TagWriteException("Vul een tekst of een URL in.")
        return NdefMessage(records.toTypedArray())
    }

    /** Legt het NDEF-bericht neer als TLV over de datasectoren (1 t/m 15 = 720 bytes). */
    private fun ndefToDataArea(msg: NdefMessage): ByteArray {
        val body = msg.toByteArray()
        val tlv = ArrayList<Byte>(body.size + 8)
        tlv.add(0x03) // NDEF-message-TLV
        if (body.size < 0xFF) {
            tlv.add(body.size.toByte())
        } else {
            tlv.add(0xFF.toByte()); tlv.add((body.size shr 8).toByte()); tlv.add((body.size and 0xFF).toByte())
        }
        for (b in body) tlv.add(b)
        tlv.add(0xFE.toByte()) // terminator
        val area = ByteArray(15 * 3 * 16) // 720
        if (tlv.size > area.size) throw TagWriteException(
            "Tekst/URL is te lang voor de tag (max. ~700 tekens samen)."
        )
        for (i in tlv.indices) area[i] = tlv[i]
        return area
    }

    /** CRC-8/MAD over de 31 bytes na de CRC-byte (info + AID's). */
    private fun madCrc(data: ByteArray): Byte {
        var crc = 0xC7
        for (i in 1 until 32) {
            crc = crc xor (data[i].toInt() and 0xFF)
            repeat(8) { crc = if (crc and 0x80 != 0) ((crc shl 1) xor 0x1D) and 0xFF else (crc shl 1) and 0xFF }
        }
        return crc.toByte()
    }

    /** Sector 0, blok 1 + 2: Mifare Application Directory die naar NDEF verwijst. */
    private fun madBlocks(): Pair<ByteArray, ByteArray> {
        val mad = ByteArray(32)
        mad[1] = 0x01 // info-byte
        for (s in 1..15) { mad[s * 2] = 0x03; mad[s * 2 + 1] = 0xE1.toByte() } // NDEF-AID per sector
        mad[0] = madCrc(mad)
        return mad.copyOfRange(0, 16) to mad.copyOfRange(16, 32)
    }

    private fun MifareClassic.authA(sector: Int, key: ByteArray): Boolean =
        try { authenticateSectorWithKeyA(sector, key) } catch (e: IOException) { false }

    fun write(tag: Tag, msg: NdefMessage): Int {
        val mfc = MifareClassic.get(tag)
            ?: throw TagWriteException("Deze telefoon kan geen MIFARE Classic-tags schrijven (of dit is geen Bambu-tag).")
        val derived = BambuTag.deriveKeys(tag.id) // sectorsleutel = uit UID afgeleide KeyA
        val area = ndefToDataArea(msg)
        val problems = mutableListOf<String>()
        var sectorsDone = 0

        try {
            mfc.connect()
            mfc.timeout = 3000
            val (mad1, mad2) = madBlocks()

            for (sector in 0..15) {
                // Open de sector met de huidige sleutel: afgeleide KeyA, of (al eerder) NDEF-sleutel.
                val curKey = derived[sector]
                if (!mfc.authA(sector, curKey) &&
                    !mfc.authA(sector, if (sector == 0) KEY_MAD else KEY_NDEF) &&
                    !mfc.authA(sector, KEY_DEF)) {
                    problems += "sector $sector: inloggen mislukt"
                    continue
                }
                val first = mfc.sectorToBlock(sector)
                val trailer = if (sector == 0) madTrailer() else dataTrailer()

                // Eerst de toegangsbits/sleutels naar NDEF zetten, daarna onder de nieuwe sleutel schrijven.
                try { mfc.writeBlock(first + 3, trailer) }
                catch (e: IOException) { problems += "sector $sector: toegangsbits niet te wijzigen (tag mogelijk nog beveiligd)"; continue }

                val newKey = if (sector == 0) KEY_MAD else KEY_NDEF
                if (!mfc.authA(sector, newKey)) { problems += "sector $sector: nieuwe sleutel werkt niet"; continue }

                if (sector == 0) {
                    // blok 0 is fabrieks-alleen-lezen; alleen MAD (blok 1 en 2) schrijven
                    mfc.writeBlock(first + 1, mad1)
                    mfc.writeBlock(first + 2, mad2)
                } else {
                    for (i in 0 until 3) {
                        val off = (sector - 1) * 48 + i * 16
                        mfc.writeBlock(first + i, area.copyOfRange(off, off + 16))
                    }
                }
                sectorsDone++
            }
        } catch (e: IOException) {
            throw TagWriteException("Verbinding met de tag verbroken. Houd de telefoon stil tegen de spoel en probeer opnieuw.")
        } finally {
            try { mfc.close() } catch (_: IOException) {}
        }

        lastProblems = problems
        if (sectorsDone == 0) throw TagWriteException(
            "Schrijven lukte niet. Mogelijk is dit geen lege/al-ontgrendelde tag, of jouw telefoon laat het wijzigen van de sleutels niet toe.\n\n" +
                    "Details: " + problems.take(6).joinToString("; ")
        )
        return sectorsDone
    }
}
