package com.ric.scantoutv5.wo

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * L'import doit accepter un classeur macro (.xlsm) et le LIRE, pas seulement l'accepter : c'est le
 * même zip OOXML qu'un .xlsx. Un refus doit nommer le fichier.
 */
class ImportNamesTest {

    @Test
    fun `les classeurs macro sont acceptes et lus`() {
        assertTrue(ImportNames.supported("SVC parts 1.xlsm"))
        assertTrue(ImportNames.supported("Base.XLSX"))
        assertTrue(ImportNames.supported("releve.csv"))
        assertFalse(ImportNames.supported("manuel.pptx"))
        assertFalse(ImportNames.supported("vieux.xls"))   // binaire d'avant 2007 : non lu
        assertFalse(ImportNames.supported("feuille.ods"))
    }

    @Test
    fun `un refus nomme le fichier`() {
        val m = ImportNames.refusal(listOf("manuel.pptx"))
        assertTrue(m.contains("manuel.pptx"))
        assertTrue(m.contains(".xlsx"))
        assertTrue(ImportNames.refusal(emptyList()).contains(".xlsm"))
    }

    @Test
    fun `un xlsm est lu comme un xlsx`() {
        val feuilles = ImportTable.readXlsxSheets(ByteArrayInputStream(xlsm()))
        assertEquals(1, feuilles.size)
        assertEquals("Sondes", feuilles[0].first)
        val lignes = feuilles[0].second.filter { r -> r.any { it.isNotBlank() } }
        assertEquals(listOf("Serial No.", "Modèle"), lignes[0].take(2))
        assertEquals("SN-AAAA-0001", lignes[1][0])
    }

    /** Classeur OOXML minimal à deux colonnes, extension .xlsm : même contenu qu'un .xlsx. */
    private fun xlsm(): ByteArray {
        fun row(r: Int, vals: List<String>): String {
            val cells = vals.mapIndexed { i, v ->
                "<c r=\"${'A' + i}$r\" t=\"inlineStr\"><is><t>$v</t></is></c>"
            }.joinToString("")
            return "<row r=\"$r\">$cells</row>"
        }
        val parts = mapOf(
            "[Content_Types].xml" to
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/></Types>",
            "_rels/.rels" to
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
            "xl/workbook.xml" to
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" " +
                "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>" +
                "<sheet name=\"Sondes\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>",
            "xl/_rels/workbook.xml.rels" to
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/></Relationships>",
            "xl/worksheets/sheet1.xml" to
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>" +
                row(1, listOf("Serial No.", "Modèle")) +
                row(2, listOf("SN-AAAA-0001", "CV1-8A")) +
                row(3, listOf("SN-AAAA-0002", "CA3-10A")) +
                "</sheetData></worksheet>",
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            parts.forEach { (name, body) ->
                z.putNextEntry(ZipEntry(name)); z.write(body.toByteArray()); z.closeEntry()
            }
        }
        return out.toByteArray()
    }
}
