package com.copy2word.app

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Fonts offered in the app. Every one of them carries Arabic glyphs. */
private val FONT_CHOICES = listOf(
    "Simplified Arabic",
    "Traditional Arabic",
    "Arial",
    "Tahoma",
    "Sakkal Majalla",
    "Simplified Arabic",
    "Times New Roman"
)
private const val DEFAULT_FONT = "Simplified Arabic"

class MainActivity : ComponentActivity() {
    private var pendingDoc: ByteArray? = null
    private var pendingName = "Copy2Word.docx"
    private val prefs by lazy { getSharedPreferences("copy2word", Context.MODE_PRIVATE) }
    private var savedFolderUri by mutableStateOf<String?>(null)
    private lateinit var folderLauncher: androidx.activity.result.ActivityResultLauncher<Uri?>
    private lateinit var exportLauncher: androidx.activity.result.ActivityResultLauncher<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedFolderUri = prefs.getString("folder_uri", null)
        folderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    prefs.edit().putString("folder_uri", uri.toString()).apply()
                    savedFolderUri = uri.toString()
                    Toast.makeText(this, "تم اختيار مجلد الحفظ. اضغط نفس الزر لحفظ التقرير", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "تعذر حفظ اختيار المجلد", Toast.LENGTH_LONG).show()
                }
            }
        }
        exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )) { uri: Uri? -> if (uri != null) writeDoc(uri) }
        setContent {
            var fontFamily by remember { mutableStateOf(prefs.getString("font", DEFAULT_FONT) ?: DEFAULT_FONT) }
            Copy2WordScreen(
                folderChosen = savedFolderUri != null,
                fontFamily = fontFamily,
                onFontChange = {
                    fontFamily = it
                    prefs.edit().putString("font", it).apply()
                },
                onChooseFolder = { folderLauncher.launch(null) },
                onExport = { name, text ->
                    pendingName = safeName(name)
                    pendingDoc = DocxWriter.create(blocksFromText(text), fontFamily)
                    val savedTree = savedFolderUri?.let(Uri::parse)
                    if (savedTree != null) saveIntoChosenFolder(savedTree)
                    else exportLauncher.launch(pendingName)
                }
            )
        }
    }

    private fun saveIntoChosenFolder(treeUri: Uri) {
        try {
            val treeDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocumentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocumentId)
            val uri = DocumentsContract.createDocument(
                contentResolver, parentDocumentUri,
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                pendingName
            )
            if (uri != null) writeDoc(uri)
            else Toast.makeText(this, "تعذر إنشاء الملف في المجلد المختار", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "تعذر الحفظ؛ اختر مجلدًا آخر", Toast.LENGTH_LONG).show()
        }
    }

    private fun writeDoc(uri: Uri) {
        val bytes = pendingDoc ?: return
        try {
            val output = contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("تعذر فتح الملف للكتابة")
            output.use { it.write(bytes) }
            pendingDoc = null
            Toast.makeText(this, "تم حفظ ملف Word بنجاح", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            // Keep the document so the same save can be retried into another folder.
            Toast.makeText(this, "تعذر حفظ الملف: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun safeName(value: String): String {
        val cleaned = value.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        return (cleaned.ifBlank { "Copy2Word" }).let {
            if (it.endsWith(".docx", true)) it else "$it.docx"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Copy2WordScreen(
    folderChosen: Boolean,
    fontFamily: String,
    onFontChange: (String) -> Unit,
    onChooseFolder: () -> Unit,
    onExport: (String, String) -> Unit
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var fileName by remember { mutableStateOf("anwr") }
    val snippets = remember { mutableStateListOf<String>() }
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager

    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF245BDB), background = Color(0xFFF5F7FC), surface = Color.White)) {
        Scaffold(containerColor = Color(0xFFF5F7FC)) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp),
                contentPadding = PaddingValues(top = 22.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column {
                        Text("Copy2Word", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF172B4D))
                        Text("من الموبايل إلى Word في ثواني", color = Color(0xFF68758B), fontSize = 14.sp)
                    }
                }
                item {
                    Card(shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("النص الجديد", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = draft, onValueChange = { draft = it },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp),
                                textStyle = TextStyle(textDirection = TextDirection.Rtl, textAlign = TextAlign.Right),
                                placeholder = { Text("الصق هنا أي نص نسخته من واتساب أو أي تطبيق...", textAlign = TextAlign.Right) },
                                minLines = 5
                            )
                            OutlinedButton(onClick = {
                                val copied = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (copied.isNotBlank()) {
                                    // Each paste starts on its own line, so every message stays a
                                    // separate paragraph in the Word file.
                                    draft = if (draft.isBlank()) copied.trim() else draft.trimEnd() + "\n" + copied.trim()
                                    Toast.makeText(context, "تمت إضافة النص بالترتيب", Toast.LENGTH_SHORT).show()
                                } else Toast.makeText(context, "مفيش نص منسوخ في Clipboard", Toast.LENGTH_SHORT).show()
                            }, modifier = Modifier.fillMaxWidth()) { Text("لصق من Clipboard") }
                            OutlinedButton(onClick = {
                                if (draft.isBlank()) {
                                    Toast.makeText(context, "الصق الرسائل الأول", Toast.LENGTH_SHORT).show()
                                } else {
                                    draft = formatWhatsAppReport(draft)
                                    Toast.makeText(context, "تم تنسيق التقرير", Toast.LENGTH_SHORT).show()
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("تنسيق التقرير") }
                            FontPicker(fontFamily, onFontChange)
                            Text(
                                if (folderChosen) "مكان الحفظ: المجلد الذي اخترته مسبقًا" else "اضغط الزر بالأسفل لاختيار مجلد الحفظ أول مرة",
                                color = Color(0xFF68758B), fontSize = 12.sp
                            )
                            OutlinedTextField(value = fileName, onValueChange = { fileName = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("اسم ملف Word") })
                            Button(onClick = {
                                if (!folderChosen) onChooseFolder()
                                else if (draft.isBlank()) Toast.makeText(context, "الصق نص الأول", Toast.LENGTH_SHORT).show()
                                else onExport(fileName, draft)
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (folderChosen) "حفظ ملف Word" else "اختيار مجلد الحفظ")
                            }
                            OutlinedButton(onClick = {
                                if (draft.isNotBlank()) {
                                    snippets.add(draft.trim()); draft = ""
                                    Toast.makeText(context, "اتضاف النص للتجميعة", Toast.LENGTH_SHORT).show()
                                } else Toast.makeText(context, "الصق نص الأول", Toast.LENGTH_SHORT).show()
                            }, modifier = Modifier.fillMaxWidth()) { Text("إضافة النص إلى ملف مجمّع") }
                        }
                    }
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Column {
                            Text("التجميعة الحالية", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text("${snippets.size} نص محفوظ مؤقتًا", color = Color(0xFF68758B), fontSize = 12.sp)
                        }
                        TextButton(onClick = { snippets.clear() }, enabled = snippets.isNotEmpty()) { Text("مسح الكل") }
                    }
                }
                if (snippets.isEmpty()) {
                    item { Box(Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(16.dp)).padding(20.dp), contentAlignment = Alignment.Center) { Text("أي نص تضيفه هنا هيتجمع في ملف Word واحد.", color = Color(0xFF68758B)) } }
                } else {
                    itemsIndexed(snippets) { index, item ->
                        Card {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(item, modifier = Modifier.weight(1f), maxLines = 2)
                                TextButton(onClick = { snippets.removeAt(index) }) { Text("حذف") }
                            }
                        }
                    }
                }
                item {
                    Button(onClick = {
                        if (snippets.isNotEmpty()) {
                            // Snippets follow each other with no blank line added between them.
                            onExport(fileName, snippets.joinToString("\n"))
                        } else Toast.makeText(context, "أضف نص واحد على الأقل للتجميعة", Toast.LENGTH_SHORT).show()
                    }, enabled = snippets.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("حفظ كل النصوص في ملف Word واحد") }
                }
            }
        }
    }
}

@Composable
private fun FontPicker(fontFamily: String, onFontChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Text("خط الملف", fontSize = 14.sp, color = Color(0xFF68758B))
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(fontFamily)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                FONT_CHOICES.forEach { choice ->
                    DropdownMenuItem(
                        text = { Text(choice) },
                        onClick = {
                            expanded = false
                            onFontChange(choice)
                        }
                    )
                }
            }
        }
    }
}
