package com.copy2word.app

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Block kinds a Word document is built from. The app never writes raw text into
 * the document; it writes blocks, so headings, body lines and bullets keep their
 * meaning in Word instead of collapsing into one flat paragraph style.
 */
enum class BlockKind { TITLE, PARENT, SUBITEM, BODY, BULLET, SPACER }

data class DocBlock(val kind: BlockKind, val text: String = "", val level: Int = 0)

/**
 * Builds a right-to-left Word document.
 *
 * The XML follows the WordprocessingML schema element order exactly, which is
 * what makes Word keep the direction, the complex-script font and the size
 * instead of silently repairing the file:
 *   - run properties: rFonts, b/bCs, sz/szCs, rtl, lang
 *   - paragraph properties: pStyle, numPr, bidi, spacing, ind, jc, rPr
 * The font is written to the complex-script slot (w:cs) as well as the Latin
 * slots, and it is declared in word/fontTable.xml, so Arabic text is drawn in
 * the chosen font and the font stays changeable in Word.
 */
object DocxWriter {

    private const val NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val DOCX_MIME =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"

    fun create(blocks: List<DocBlock>, font: String): ByteArray {
        val family = font.ifBlank { "Arial" }
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            fun entry(name: String, value: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            entry("[Content_Types].xml", contentTypes())
            entry("_rels/.rels", packageRels())
            entry("word/document.xml", document(blocks, family))
            entry("word/_rels/document.xml.rels", documentRels())
            entry("word/styles.xml", styles(family))
            entry("word/settings.xml", settings())
            entry("word/fontTable.xml", fontTable(family))
        }
        return output.toByteArray()
    }

    // ---------------------------------------------------------------- document

    private fun document(blocks: List<DocBlock>, font: String): String {
        val body = StringBuilder()
        for (block in blocks) {
            body.append(paragraph(block, font))
        }
        if (body.isEmpty()) body.append(paragraph(DocBlock(BlockKind.BODY, ""), font))
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="$NS"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="764" w:right="746" w:bottom="720" w:left="540" w:header="360" w:footer="360" w:gutter="0"/><w:bidi/></w:sectPr></w:body></w:document>"""
    }

    private fun paragraph(block: DocBlock, font: String): String = when (block.kind) {
        BlockKind.TITLE -> paragraphXml(block.text, font, "Title", bold = true, size = 28, before = 0, after = 0, bullet = false, indentStart = 0)
        BlockKind.PARENT -> paragraphXml(block.text, font, null, bold = false, size = 24, before = 0, after = 0, bullet = false, indentStart = 0)
        // A sub-item sits one level inside the parent item above it, and two
        // levels when the line was indented in the source text.
        BlockKind.SUBITEM -> paragraphXml(block.text, font, null, bold = false, size = 24, before = 0, after = 0, bullet = false, indentStart = 720 * block.level.coerceAtLeast(1))
        BlockKind.BODY -> paragraphXml(block.text, font, null, bold = false, size = 24, before = 0, after = 0, bullet = false, indentStart = 0)
        BlockKind.BULLET -> paragraphXml(block.text, font, null, bold = false, size = 24, before = 0, after = 0, bullet = true, indentStart = 360)
        BlockKind.SPACER -> paragraphXml("", font, null, bold = false, size = 24, before = 0, after = 0, bullet = false, indentStart = 0)
    }

    private fun paragraphXml(
        text: String,
        font: String,
        styleId: String?,
        bold: Boolean,
        size: Int,
        before: Int,
        after: Int,
        bullet: Boolean,
        indentStart: Int,
        line: Int = 240
    ): String {
        val pStyle = if (styleId == null) "" else """<w:pStyle w:val="$styleId"/>"""
        val ind = when {
            bullet -> """<w:ind w:start="$indentStart" w:hanging="360"/>"""
            indentStart > 0 -> """<w:ind w:start="$indentStart"/>"""
            else -> ""
        }
        val rpr = runProps(font, bold, size)
        val body = if (bullet) "\u2022 $text" else text
        val content = if (body.isEmpty()) {
            ""
        } else {
            """<w:r>$rpr<w:t xml:space="preserve">${xmlEscape(body)}</w:t></w:r>"""
        }
        return """<w:p><w:pPr>$pStyle<w:bidi/><w:spacing w:before="$before" w:after="$after" w:line="$line" w:lineRule="auto"/>$ind<w:jc w:val="left"/>$rpr</w:pPr>$content</w:p>"""
    }

    /** Schema order for CT_RPr: rFonts, b, bCs, sz, szCs, rtl, lang. */
    private fun runProps(font: String, bold: Boolean, size: Int): String {
        val b = if (bold) "<w:b/><w:bCs/>" else ""
        // w:hint="cs" tells Word to use the complex-script font for characters
        // whose script is ambiguous (spaces, digits, punctuation) instead of the
        // Latin one, so an Arabic line keeps a single font end to end.
        return """<w:rPr><w:rFonts w:ascii="$font" w:hAnsi="$font" w:cs="$font" w:hint="cs"/>$b<w:sz w:val="$size"/><w:szCs w:val="$size"/><w:rtl/><w:lang w:val="en-US" w:bidi="ar-EG"/></w:rPr>"""
    }

    // ------------------------------------------------------------------ parts

    private fun contentTypes(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="$DOCX_MIME"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/><Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/><Override PartName="/word/fontTable.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.fontTable+xml"/></Types>"""

    private fun packageRels(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""

    private fun documentRels(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/fontTable" Target="fontTable.xml"/></Relationships>"""

    private fun settings(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:settings xmlns:w="$NS"><w:defaultTabStop w:val="720"/><w:compat><w:compatSetting w:name="compatibilityMode" w:uri="http://schemas.microsoft.com/office/word" w:val="15"/></w:compat><w:themeFontLang w:val="en-US" w:bidi="ar-EG"/></w:settings>"""

    /**
     * Every font the app offers is an Arabic-capable font, so the entry declares
     * the Arabic character set (0xB2) rather than the ANSI one (0x00). Word uses
     * this value to choose a substitute when the font is missing, and with 0x00
     * it can pick a Latin-only font and lose the Arabic text. The family is a
     * style hint: roman for the Naskh/serif faces, swiss for the rest.
     */
    private fun fontTable(font: String): String {
        val family = if (font in SERIF_FONTS) "roman" else "swiss"
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:fonts xmlns:w="$NS"><w:font w:name="$font"><w:charset w:val="B2"/><w:family w:val="$family"/><w:pitch w:val="variable"/></w:font></w:fonts>"""
    }

    private val SERIF_FONTS = setOf("Traditional Arabic", "Times New Roman", "Simplified Arabic")

    private fun styles(font: String): String {
        val baseRpr = """<w:rPr><w:rFonts w:ascii="$font" w:hAnsi="$font" w:cs="$font" w:hint="cs"/><w:sz w:val="24"/><w:szCs w:val="24"/><w:rtl/><w:lang w:val="en-US" w:bidi="ar-EG"/></w:rPr>"""
        val basePpr = """<w:pPr><w:bidi/><w:jc w:val="left"/></w:pPr>"""
        val titleRpr = """<w:rPr><w:rFonts w:ascii="$font" w:hAnsi="$font" w:cs="$font" w:hint="cs"/><w:b/><w:bCs/><w:sz w:val="28"/><w:szCs w:val="28"/><w:rtl/><w:lang w:val="en-US" w:bidi="ar-EG"/></w:rPr>"""
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="$NS"><w:docDefaults><w:rPrDefault>$baseRpr</w:rPrDefault><w:pPrDefault>$basePpr</w:pPrDefault></w:docDefaults><w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/>$basePpr$baseRpr</w:style><w:style w:type="paragraph" w:styleId="Title"><w:name w:val="Title"/><w:basedOn w:val="Normal"/><w:next w:val="Normal"/><w:qFormat/><w:pPr><w:bidi/><w:spacing w:before="0" w:after="0"/><w:jc w:val="left"/></w:pPr>$titleRpr</w:style></w:styles>"""
    }

    /**
     * Removes characters XML 1.0 forbids and escapes the rest. A stray control
     * character from a copy-paste would otherwise make the whole package
     * unreadable, and Word answers that with a repair prompt.
     */
    private fun sanitize(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch == '\t' || ch == '\n' || ch == '\r' -> sb.append(ch)
                ch.code < 0x20 -> {}                 // other C0 controls
                ch.code in 0x7F..0x9F -> {}          // DEL and C1 controls
                ch == '\uFEFF' -> {}                 // stray byte-order mark
                ch == '\uFFFE' || ch == '\uFFFF' -> {}
                Character.isHighSurrogate(ch) -> {
                    if (i + 1 < value.length && Character.isLowSurrogate(value[i + 1])) {
                        sb.append(ch).append(value[i + 1])
                        i++
                    }
                    // a lone high surrogate is dropped
                }
                Character.isLowSurrogate(ch) -> {}   // a lone low surrogate is dropped
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    private fun xmlEscape(value: String): String = sanitize(value)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
