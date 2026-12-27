package com.copy2word.app

// Text handling for the report and for turning visible text into document
// blocks. No Android dependency: this file compiles and runs on a plain JVM,
// which is how the exported document is tested outside the phone.

internal val BIDI_MARKS = Regex("[\u200e\u200f\u202a-\u202e\u2066-\u2069]")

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

private const val ARABIC_DIGITS = "\u0660\u0661\u0662\u0663\u0664\u0665\u0666\u0667\u0668\u0669"
private const val PERSIAN_DIGITS = "\u06F0\u06F1\u06F2\u06F3\u06F4\u06F5\u06F6\u06F7\u06F8\u06F9"

/** Arabic-Indic and Persian digits become ASCII, so one pattern reads every locale. */
internal fun normalizeDigits(value: String): String {
    val out = StringBuilder(value.length)
    for (ch in value) {
        val ar = ARABIC_DIGITS.indexOf(ch)
        val fa = PERSIAN_DIGITS.indexOf(ch)
        when {
            ar >= 0 -> out.append('0' + ar)
            fa >= 0 -> out.append('0' + fa)
            else -> out.append(ch)
        }
    }
    return out.toString()
}

// A date, a time, or the day word WhatsApp writes instead of a date.
private val DATE_PART = Regex("""^[0-9]{1,4}\s*[/.\-]\s*[0-9]{1,2}(?:\s*[/.\-]\s*[0-9]{1,4})?""")
private val TIME_PART = Regex(
    """^[0-9]{1,2}\s*[:.]\s*[0-9]{2}(?:\s*[:.]\s*[0-9]{2})?""" +
        """(?:\s*(?:AM|PM|ص|م|صباحا|مساء|صباحاً|مساءً))?""",
    RegexOption.IGNORE_CASE
)
private val BRACKET_PART = Regex("""^\[\s*([^\]]{0,60})\]\s*""")
private val NAME_HEADER = Regex("""^([^:\r\n]{1,60}?)\s*:\s*""")

/** Day words that stand in for a date in a copied message. */
private val DAY_WORDS = listOf(
    "اليوم", "أمس", "امس", "الأحد", "الاحد", "الإثنين", "الاثنين", "الثلاثاء",
    "الأربعاء", "الاربعاء", "الخميس", "الجمعة", "الجمعه", "السبت",
    "today", "yesterday", "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"
)

/** Characters that only separate the parts of a header. */
private const val SEPARATORS = " \t-–—،,|:"

private fun trimSeparators(value: String): String = value.trimStart(*SEPARATORS.toCharArray())

/** True when the whole value is a date, a time or a day word, and nothing else. */
private fun looksLikeStamp(value: String): Boolean {
    var rest = trimSeparators(normalizeDigits(value).trim())
    var saw = false
    while (rest.isNotEmpty()) {
        val date = DATE_PART.find(rest)
        if (date != null && date.range.first == 0) { rest = trimSeparators(rest.substring(date.range.last + 1)); saw = true; continue }
        val time = TIME_PART.find(rest)
        if (time != null && time.range.first == 0) { rest = trimSeparators(rest.substring(time.range.last + 1)); saw = true; continue }
        val day = DAY_WORDS.firstOrNull { rest.startsWith(it, ignoreCase = true) }
        if (day != null) { rest = trimSeparators(rest.substring(day.length)); saw = true; continue }
        break
    }
    return saw && rest.isEmpty()
}

/**
 * Removes the date, the time and the day word from the front of a line, in any
 * order and any number of times. Returns what is left and whether anything was
 * removed. A date that follows the start of real text is left alone.
 */
internal fun stripStamps(line: String): Pair<String, Boolean> {
    var s = line.trimStart()
    var saw = false
    var changed = true
    while (changed) {
        changed = false
        val norm = normalizeDigits(s)
        val bracket = BRACKET_PART.find(norm)
        if (bracket != null && bracket.range.first == 0 && looksLikeStamp(bracket.groupValues[1])) {
            s = s.substring(bracket.range.last + 1).trimStart()
            saw = true; changed = true; continue
        }
        if (saw) {
            val trimmed = trimSeparators(s)
            if (trimmed != s) { s = trimmed; changed = true }
        }
        val rest = normalizeDigits(s)
        val date = DATE_PART.find(rest)
        if (date != null && date.range.first == 0) {
            s = s.substring(date.range.last + 1); saw = true; changed = true; continue
        }
        val time = TIME_PART.find(rest)
        if (time != null && time.range.first == 0) {
            s = s.substring(time.range.last + 1); saw = true; changed = true; continue
        }
        val day = DAY_WORDS.firstOrNull { rest.startsWith(it, ignoreCase = true) }
        if (day != null) {
            val after = trimSeparators(rest.substring(day.length))
            val onlyDay = rest.substring(day.length).isBlank()
            val stampFollows = DATE_PART.find(after)?.range?.first == 0 || TIME_PART.find(after)?.range?.first == 0
            if (onlyDay || stampFollows) {
                s = s.substring(day.length); saw = true; changed = true; continue
            }
        }
    }
    return s.trimStart() to saw
}

internal fun stripDateTime(line: String): String = stripStamps(line).first

/**
 * Lines WhatsApp writes by itself: a deleted message, a voice message, a call.
 * They are not part of the letter and are dropped, whatever the locale.
 */
private val SYSTEM_LINE = Regex(
    """^(?:تم\s+حذف\s+هذه\s+الرسالة|تم\s+حذف\s+الرسالة|هذه\s+الرسالة\s+(?:تم\s+حذفها|حُذفت|حذفت)|تم\s+الحذف|""" +
        """رسالة\s+صوتية(?:\s*\(\s*[0-9:\u0660-\u0669\u06F0-\u06F9]+\s*\))?|""" +
        """مكالمة\s+(?:صوتية|فيديو|فائتة|واردة|صادرة)(?:\s+(?:فائتة|واردة|صادرة))?|""" +
        """this\s+message\s+was\s+deleted|you\s+deleted\s+this\s+message|""" +
        """voice\s+message(?:\s*\([0-9:]+\))?|missed\s+(?:voice|video)\s+call)\.?$""",
    RegexOption.IGNORE_CASE
)

internal fun isSystemLine(text: String): Boolean = SYSTEM_LINE.matches(text.trim())

/** Labels that look like "Name:" but are content, never a sender. */
private val CONTENT_LABELS = setOf(
    "ملاحظة", "ملاحظه", "تنبيه", "ملحوظة", "ملحوظه", "بند", "عنوان", "الموضوع", "الخلاصة",
    "المرجع", "التاريخ", "رقم", "بشأن", "نسخة", "مرفقات", "صادر", "وارد", "ملحق", "الوقت"
)

private fun cleanName(raw: String): String = raw.trim().trimStart('~', ' ', '-', '–', '—').trim()

/**
 * WhatsApp marks a sender that is not in the address book with «~», and labels
 * the user's own messages «أنت». Both are a sender wherever they appear.
 */
private fun isMarkedSender(raw: String, cleaned: String): Boolean =
    raw.trimStart().startsWith("~") || cleaned == "أنت" || cleaned == "انت" ||
        cleaned.equals("you", ignoreCase = true)

/**
 * A sender name, a phone number or «أنت». A line that reads like a sentence,
 * carries punctuation, or is a label inside the letter is never a sender.
 */
internal fun looksLikeSender(name: String): Boolean {
    val n = cleanName(name)
    if (n.isEmpty() || n.length > 40) return false
    if (n.any { it == ':' || it == '.' || it == '؟' || it == '!' }) return false
    if (n.any { it in "-–—،,؛;()[]«»\"" }) return false
    if (n.split(Regex("\\s+")).size > 4) return false
    if (n in CONTENT_LABELS) return false
    if (looksLikeStamp(n)) return false
    return true
}

/**
 * Returns the line without its WhatsApp header, plus whether a header was
 * removed. The date and time are removed wherever they sit in front of the
 * message; a sender name is removed when it came with a date, when the same
 * name appears in a dated header elsewhere in the paste, or when the line is
 * one of the first three lines of the text.
 */
internal fun parseLine(line: String, senders: Set<String>, allowNameOnly: Boolean): Pair<String, Boolean> {
    val trimmed = line.trimStart()
    val (rest, sawStamp) = stripStamps(trimmed)
    if (sawStamp && rest.isBlank()) return "" to true

    val source = if (sawStamp) rest else trimmed
    val nameMatch = NAME_HEADER.find(source)
    if (nameMatch != null && nameMatch.range.first == 0) {
        val name = cleanName(nameMatch.groupValues[1])
        val marked = isMarkedSender(nameMatch.groupValues[1], name)
        if (looksLikeSender(name) && (sawStamp || marked || name in senders || allowNameOnly)) {
            return source.substring(nameMatch.range.last + 1).trimStart() to true
        }
    }
    // A date with no sender in front of it: a header only when it opened the text.
    if (sawStamp && allowNameOnly) return rest to true
    return trimmed to false
}

/**
 * Builds the report: his own text with every WhatsApp header removed, one
 * paragraph per line. No line is invented, reordered or reworded.
 */
internal fun formatWhatsAppReport(raw: String): String {
    val lines = raw.replace("\r\n", "\n").replace('\r', '\n')
        .split("\n")
        .map { BIDI_MARKS.replace(it, "") }

    // Pass 1: sender names that appear in a dated header anywhere in the paste.
    val senders = mutableSetOf<String>()
    for (line in lines) {
        val (rest, sawStamp) = stripStamps(line)
        if (!sawStamp) continue
        val nameMatch = NAME_HEADER.find(rest) ?: continue
        val name = cleanName(nameMatch.groupValues[1])
        if (looksLikeSender(name)) senders.add(name)
    }

    // Pass 2: drop every header, keep the messages in their original order.
    val messages = mutableListOf<String>()
    var current = StringBuilder()

    fun finishMessage() {
        val value = current.toString().trim()
        if (value.isNotBlank()) messages.add(value)
        current = StringBuilder()
    }

    var seen = 0
    for (line in lines) {
        if (line.isBlank()) {
            if (current.isNotEmpty()) current.append('\n')
            continue
        }
        val early = seen < 3
        val (body, hadHeader) = parseLine(line, senders, allowNameOnly = early)
        seen++
        if (body.isBlank() || isSystemLine(body)) {
            // A header on its own line ends the previous message.
            if (hadHeader) finishMessage()
            continue
        }
        if (hadHeader) finishMessage() else if (current.isNotEmpty()) current.append('\n')
        current.append(body)
    }
    finishMessage()

    // Nothing is added in front of or between the lines: the letter's own first
    // line stays its title, and the lines stay as compact as the original.
    return messages.joinToString("\n")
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

/** A line that is already a list item with a real bullet character. */
internal fun bulletText(line: String): String? {
    for (marker in listOf("• ", "* ", "● ")) {
        if (line.startsWith(marker)) return line.removePrefix(marker).trim()
    }
    return null
}

/** "أ- ", "ب- ", "١- ", "1- ": a parent item in an Arabic letter. Kept as text. */
private val PARENT_ITEM = Regex("""^[أ-ي٠-٩0-9]{1,3}\s*[-–—]\s*""")

internal fun isParentItem(line: String): Boolean = PARENT_ITEM.containsMatchIn(line)

/**
 * A dash at the start of a line is a sub-item, not a bullet: the letter keeps
 * the dash and the line is indented inside the parent item above it. Two or
 * more leading spaces push it one level deeper.
 */
internal fun subItemLevel(raw: String): Int {
    val trimmed = raw.trimStart()
    if (!(trimmed.startsWith("- ") || trimmed.startsWith("– ") || trimmed.startsWith("— "))) return 0
    val spaces = raw.length - trimmed.length
    return if (spaces >= 2) 2 else 1
}

/**
 * The first line is the document title when it is short, is not a WhatsApp
 * header, does not end like a sentence, and the text carries more lines after
 * it. That is what turns «إدارة الأزمات والكوارث» or «تقرير الأعمال» into the
 * heading of the letter instead of another body line.
 */
internal fun isTitleLine(raw: String, remainingContentLines: Int): Boolean {
    val line = stripBidi(raw).trim()
    if (line.isEmpty() || remainingContentLines < 2) return false
    if (line.length > 45) return false
    if (line.any { it == ':' } || line.endsWith("،") || line.endsWith(".") || line.endsWith("؟")) return false
    val (_, hadHeader) = parseLine(line, emptySet(), allowNameOnly = false)
    if (hadHeader) return false
    if (subItemLevel(raw) > 0 || bulletText(line) != null || isParentItem(line)) return false
    return true
}

/**
 * Turns the visible text into document blocks. Whatever the text box shows is
 * what the Word file contains: a short first line becomes the document title,
 * «أ-» lines stay parent items, lines starting with a dash become indented
 * sub-items, real bullet characters stay bullets, and every other line stays
 * its own paragraph.
 */
internal fun blocksFromText(text: String): List<DocBlock> {
    val lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n")
    val contentLines = lines.count { stripBidi(it).isNotBlank() }
    val blocks = mutableListOf<DocBlock>()
    var seenContent = 0
    for (raw in lines) {
        val line = stripBidi(raw).trim()
        if (line.isEmpty()) {
            if (blocks.isNotEmpty() && blocks.last().kind != BlockKind.SPACER) blocks.add(DocBlock(BlockKind.SPACER))
            continue
        }
        val bullet = bulletText(line)
        val level = subItemLevel(raw)
        when {
            seenContent == 0 && isTitleLine(raw, contentLines - 1) -> blocks.add(DocBlock(BlockKind.TITLE, line))
            bullet != null -> blocks.add(DocBlock(BlockKind.BULLET, stabilizeTrailingPunctuation(bullet)))
            level > 0 -> blocks.add(DocBlock(BlockKind.SUBITEM, stabilizeTrailingPunctuation(line), level))
            isParentItem(line) -> blocks.add(DocBlock(BlockKind.PARENT, stabilizeTrailingPunctuation(line)))
            else -> blocks.add(DocBlock(BlockKind.BODY, stabilizeTrailingPunctuation(line)))
        }
        seenContent++
    }
    while (blocks.isNotEmpty() && blocks.last().kind == BlockKind.SPACER) blocks.removeAt(blocks.size - 1)
    return blocks
}
