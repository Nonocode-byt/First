package com.copy2word.app

// Text handling for the report and for turning visible text into document
// blocks. No Android dependency: this file compiles and runs on a plain JVM,
// which is how the exported document is tested outside the phone.

internal val BIDI_MARKS = Regex("[\u200e\u200f\u202a-\u202e\u2066-\u2069]")

internal const val REPORT_TITLE = "تقرير الأعمال"

// ---------------------------------------------------------------------------
// WhatsApp headers
// ---------------------------------------------------------------------------
// A copy carries the date, the time and the sender in front of every message.
// Every form below is removed, whether it sits on the same line as the text or
// on its own line above it, in Latin or Arabic-Indic digits:
//
//   [27/12/2026, 1:58 AM] Name: text
//   27/12/2026, 1:58 AM - Name: text
//   ٢٧‏/١٢‏/٢٠٢٦، ١:٥٨ ص - أنور: text
//   أنور: text                         (group chat, name and no date)
//   ٢٧‏/١٢‏/٢٠٢٦، ١:٥٨ ص                (date and no name, nothing after it)

private const val DIGITS = "[0-9\u0660-\u0669\u06F0-\u06F9]"

private val BRACKET_HEADER = Regex("""^\[\s*[^\]\r\n]{1,60}\]\s*""")

private val DATED_HEADER = Regex(
    """^(?:[A-Za-z]{3,10}|[\u0600-\u06FF]{3,10})?[،,]?\s*""" +
        DIGITS + """{1,2}\s*[/\-.]\s*""" + DIGITS + """{1,2}\s*[/\-.]\s*""" + DIGITS + """{2,4}""" +
        """\s*[،,]?\s+""" + DIGITS + """{1,2}\s*[:.]\s*""" + DIGITS + """{2}(?:\s*[:.]\s*""" + DIGITS + """{2})?""" +
        """\s*(?:AM|PM|ص|م|صباحا|مساء)?\s*(?:[-–—]\s*)?""",
    RegexOption.IGNORE_CASE
)

private val TIME_ONLY_HEADER = Regex(
    """^""" + DIGITS + """{1,2}\s*[:.]\s*""" + DIGITS + """{2}(?:\s*[:.]\s*""" + DIGITS + """{2})?\s*""" +
        """(?:AM|PM|ص|م)?\s*(?:[-–—]\s*)?""",
    RegexOption.IGNORE_CASE
)

private val NAME_HEADER = Regex("""^([^:\r\n]{1,60}?):\s?""")

/** Labels that look like "Name:" but are content, never a sender. */
private val CONTENT_LABELS = setOf(
    "ملاحظة", "ملاحظه", "تنبيه", "ملحوظة", "ملحوظه", "بند", "عنوان", "الموضوع", "الخلاصة"
)

internal fun looksLikeSender(name: String): Boolean =
    name.isNotEmpty() && name.length <= 40 && name.none { it.isDigit() } &&
        name.split(' ').size <= 3 && name !in CONTENT_LABELS

/** Removes a leading bracketed date, date, or time, repeating while one matches. */
internal fun stripDateTime(line: String): String {
    var s = line.trimStart()
    while (true) {
        val bracket = BRACKET_HEADER.find(s)
        val dated = DATED_HEADER.find(s)
        val timeOnly = TIME_ONLY_HEADER.find(s)
        val match = when {
            bracket != null && bracket.range.first == 0 -> bracket
            dated != null && dated.range.first == 0 -> dated
            timeOnly != null && timeOnly.range.first == 0 -> timeOnly
            else -> null
        } ?: break
        s = s.substring(match.range.last + 1).trimStart()
    }
    return s
}

/**
 * Returns the message text with the WhatsApp header removed, plus whether a
 * header was removed at all. A sender name is removed when a date was just
 * removed, when the same sender appears in a dated header elsewhere in the
 * paste, or when the line is the first one (a single copied message).
 */
internal fun parseLine(line: String, senders: Set<String>, allowNameOnly: Boolean): Pair<String, Boolean> {
    val withoutDate = stripDateTime(line)
    var text = withoutDate
    var hadHeader = withoutDate != line.trimStart()

    val nameMatch = NAME_HEADER.find(text)
    if (nameMatch != null && nameMatch.range.first == 0) {
        val name = nameMatch.groupValues[1].trim()
        if (looksLikeSender(name) && (hadHeader || name in senders || allowNameOnly)) {
            text = text.substring(nameMatch.range.last + 1).trimStart()
            hadHeader = true
        }
    }
    return text to hadHeader
}

/**
 * Builds the report: the title, then his own text with every WhatsApp header
 * removed and every message kept as its own paragraph. No category lines are
 * invented and no message is reordered.
 */
internal fun formatWhatsAppReport(raw: String): String {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n')
        .split("\n")
        .map { BIDI_MARKS.replace(it, "") }

    // Pass 1: sender names that appear in a dated header anywhere in the paste.
    val senders = mutableSetOf<String>()
    for (line in lines) {
        val withoutDate = stripDateTime(line)
        if (withoutDate == line.trimStart()) continue
        val nameMatch = NAME_HEADER.find(withoutDate)
        if (nameMatch != null && nameMatch.range.first == 0) {
            val name = nameMatch.groupValues[1].trim()
            if (looksLikeSender(name)) senders.add(name)
        }
    }

    // Pass 2: drop every header, keep the messages in their original order.
    val messages = mutableListOf<String>()
    var current = StringBuilder()

    fun finishMessage() {
        val value = current.toString().trim()
        if (value.isNotBlank()) messages.add(value)
        current = StringBuilder()
    }

    var noContentYet = true
    for (line in lines) {
        if (line.isBlank()) {
            if (current.isNotEmpty()) current.append('\n')
            continue
        }
        val (body, hadHeader) = parseLine(line, senders, allowNameOnly = noContentYet)
        if (body.isBlank()) {
            // A header on its own line ends the previous message.
            if (hadHeader) finishMessage()
            continue
        }
        if (hadHeader) finishMessage() else if (current.isNotEmpty()) current.append('\n')
        current.append(body)
        noContentYet = false
    }
    finishMessage()

    return buildString {
        append(REPORT_TITLE)
        messages.forEach { message ->
            append("\n\n")
            append(message)
        }
    }
}

// ---------------------------------------------------------------------------
// Text -> document blocks
// ---------------------------------------------------------------------------

internal fun stripBidi(value: String): String = BIDI_MARKS.replace(value, "")

private val TRAILING_PUNCTUATION = Regex("""[.!?,;:)\]\u060C\u061F]+$""")
private val LATIN_TAIL = Regex("""[A-Za-z][A-Za-z0-9)'"\]]*$""")

/**
 * A line that ends in a Latin sentence inside a right-to-left paragraph puts
 * its final full stop at the far left, because a trailing neutral takes the
 * paragraph direction. Adding an invisible LEFT-TO-RIGHT MARK after the
 * punctuation keeps it next to the Latin text, which is where a reader expects
 * it. The visible text in the app is not changed.
 */
internal fun stabilizeTrailingPunctuation(line: String): String {
    val trimmed = line.trimEnd()
    if (trimmed.isEmpty() || trimmed.endsWith("\u200E")) return line
    val punct = TRAILING_PUNCTUATION.find(trimmed)?.value ?: return line
    val before = trimmed.dropLast(punct.length)
    return if (LATIN_TAIL.containsMatchIn(before)) trimmed + "\u200E" else line
}

internal fun bulletText(line: String): String? {
    for (marker in listOf("• ", "- ", "* ", "– ", "— ", "● ")) {
        if (line.startsWith(marker)) return line.removePrefix(marker).trim()
    }
    return null
}

/**
 * Turns the visible text into document blocks. Whatever the text box shows is
 * what the Word file contains: the title line becomes the document title, a
 * line that already starts as a list item becomes a Word bullet, and every
 * other line stays its own paragraph. No structure is invented.
 */
internal fun blocksFromText(text: String): List<DocBlock> {
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    val blocks = mutableListOf<DocBlock>()
    var titlePending = true
    for (raw in lines) {
        val line = stripBidi(raw).trim()
        if (line.isEmpty()) {
            if (blocks.isNotEmpty() && blocks.last().kind != BlockKind.SPACER) blocks.add(DocBlock(BlockKind.SPACER))
            continue
        }
        val bullet = bulletText(line)
        when {
            line == REPORT_TITLE && titlePending -> blocks.add(DocBlock(BlockKind.TITLE, line))
            bullet != null -> blocks.add(DocBlock(BlockKind.BULLET, stabilizeTrailingPunctuation(bullet)))
            else -> blocks.add(DocBlock(BlockKind.BODY, stabilizeTrailingPunctuation(line)))
        }
        titlePending = false
    }
    while (blocks.isNotEmpty() && blocks.last().kind == BlockKind.SPACER) blocks.removeAt(blocks.size - 1)
    return blocks
}
