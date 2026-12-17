package com.novaai.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import android.graphics.BitmapFactory
import android.graphics.Bitmap
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.UUID
import android.util.Base64

private val Space = Color(0xFF080B18)
private val Panel = Color(0xFF11182B)
private val Violet = Color(0xFF9B7BFF)
private val Cyan = Color(0xFF58D9F5)
private val Muted = Color(0xFF9AA7C2)

private val novaModes = listOf(
    "Обычный" to "Отвечай ясно, полезно и по делу.",
    "Программист" to "Ты опытный программист. Объясняй решения, пиши надёжный код и отмечай важные нюансы.",
    "Учитель" to "Ты терпеливый преподаватель. Объясняй пошагово, простым языком и проверяй понимание.",
    "Аналитик" to "Ты аналитик. Структурируй факты, сравнивай варианты, указывай допущения и риски.",
    "Писатель" to "Ты профессиональный автор. Пиши выразительно, грамотно и подстраивай стиль под задачу.",
    "Творческий" to "Предлагай оригинальные идеи, необычные подходы и несколько вариантов, когда это полезно."
)

data class ChatLine(val role: String, val text: String, val attachmentName: String? = null)
data class ChatSession(val id: String, val title: String, val lines: List<ChatLine>)
private data class PickedAttachment(
    val name: String,
    val mime: String,
    val imageBase64: String? = null,
    val extractedText: String? = null
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NovaApp() }
    }
}

private fun securePreferences(context: Context): android.content.SharedPreferences {
    val secureName = "NovaSecureSettings"
    return try {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            secureName,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (_: Exception) {
        context.getSharedPreferences("NovaSettings", Context.MODE_PRIVATE)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovaApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("NovaSettings", Context.MODE_PRIVATE) }
    val secretPrefs = remember { securePreferences(context) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "") ?: "") }
    var apiKey by remember {
        mutableStateOf(secretPrefs.getString("apiKey", null)
            ?: prefs.getString("apiKey", "") ?: "")
    }
    var model by remember {
        mutableStateOf(
            prefs.getString("model", null)?.let { saved ->
                if (saved == "@cf/meta/llama-3.1-8b-instruct-fast")
                    "@cf/zai-org/glm-4.7-flash" else saved
            } ?: "@cf/zai-org/glm-4.7-flash"
        )
    }
    var darkMode by remember { mutableStateOf(prefs.getBoolean("darkMode", true)) }
    var message by remember { mutableStateOf("") }
    var pythonLabOpen by remember { mutableStateOf(false) }
    val defaultPythonCode = prefs.getString("pythonCode", "print(\"Привет из NOVA!\")") ?: ""
    var pythonProjects by remember {
        mutableStateOf(
            runCatching {
                val stored = JSONObject(prefs.getString("pythonProjects", "{}") ?: "{}")
                val loaded = linkedMapOf<String, String>()
                val iterator = stored.keys()
                while (iterator.hasNext()) {
                    val name = iterator.next()
                    loaded[name] = stored.optString(name, "")
                }
                loaded.takeIf { it.isNotEmpty() } ?: mapOf("Мой проект" to defaultPythonCode)
            }.getOrDefault(mapOf("Мой проект" to defaultPythonCode))
        )
    }
    var selectedPythonProject by remember {
        mutableStateOf(
            prefs.getString("selectedPythonProject", null)
                .takeIf { it != null && pythonProjects.containsKey(it) }
                ?: pythonProjects.keys.first()
        )
    }
    var pythonProjectMenuOpen by remember { mutableStateOf(false) }
    var pythonCode by remember {
        mutableStateOf(pythonProjects[selectedPythonProject] ?: defaultPythonCode)
    }
    var pythonInput by remember { mutableStateOf("") }
    var pythonOutput by remember { mutableStateOf("Здесь появится результат выполнения.") }
    var pythonRunning by remember { mutableStateOf(false) }
    var pythonPrompt by remember { mutableStateOf("") }
    var pythonGenerating by remember { mutableStateOf(false) }
    var pythonRenameOpen by remember { mutableStateOf(false) }
    var pythonRenameValue by remember { mutableStateOf("") }
    var pythonDeleteOpen by remember { mutableStateOf(false) }
    var pythonReplaceConfirmOpen by remember { mutableStateOf(false) }
    var pythonPendingCode by remember { mutableStateOf("") }
    var novaCloudToken by remember {
        mutableStateOf(secretPrefs.getString("novaCloudToken", "") ?: "")
    }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("NOVA готова. Выбери режим и начни диалог.") }
    var settingsOpen by remember { mutableStateOf(false) }
    var chatMenuOpen by remember { mutableStateOf(false) }
    var selectedMode by remember { mutableStateOf("Обычный") }
    var modeMenuOpen by remember { mutableStateOf(false) }
    var attachment by remember { mutableStateOf<PickedAttachment?>(null) }
    var voiceListening by remember { mutableStateOf(false) }
    var speakReplies by remember { mutableStateOf(true) }
    var encryptedStorageAvailable by remember { mutableStateOf(secretPrefs !== prefs) }
    var localMemory by remember {
        mutableStateOf(
            secretPrefs.getString("localMemory", null)
                ?: prefs.getString("localMemory", "")
                ?: ""
        )
    }
    var speechRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val activity = context as? ComponentActivity

    LaunchedEffect(Unit) {
        // Migrate the old plaintext API key into encrypted preferences when encryption is available.
        try {
            if (secretPrefs !== prefs && secretPrefs.getString("apiKey", null).isNullOrBlank()) {
                val oldKey = prefs.getString("apiKey", null)
                if (!oldKey.isNullOrBlank()) {
                    secretPrefs.edit().putString("apiKey", oldKey).apply()
                    prefs.edit().remove("apiKey").apply()
                }
            }
        } catch (_: Exception) {
            status = "Не удалось включить защищённое хранилище. Старые настройки сохранены."
        }
    }
    LaunchedEffect(endpoint) { prefs.edit().putString("endpoint", endpoint).apply() }
    LaunchedEffect(model) { prefs.edit().putString("model", model).apply() }
    LaunchedEffect(darkMode) { prefs.edit().putBoolean("darkMode", darkMode).apply() }
    LaunchedEffect(apiKey) { secretPrefs.edit().putString("apiKey", apiKey).apply() }
    LaunchedEffect(novaCloudToken) {
        secretPrefs.edit().putString("novaCloudToken", novaCloudToken).apply()
    }
    LaunchedEffect(pythonCode, selectedPythonProject) {
        pythonProjects = pythonProjects + (selectedPythonProject to pythonCode)
        prefs.edit()
            .putString("pythonCode", pythonCode)
            .putString("selectedPythonProject", selectedPythonProject)
            .apply()
    }
    LaunchedEffect(pythonProjects) {
        val saved = JSONObject()
        pythonProjects.forEach { (name, code) -> saved.put(name, code) }
        prefs.edit().putString("pythonProjects", saved.toString()).apply()
    }
    LaunchedEffect(localMemory) {
        try {
            secretPrefs.edit().putString("localMemory", localMemory).apply()
            if (encryptedStorageAvailable) {
                prefs.edit().remove("localMemory").apply()
            }
        } catch (_: Exception) {
            prefs.edit().putString("localMemory", localMemory).apply()
            encryptedStorageAvailable = false
            status = "Защищённое хранилище недоступно. Память сохранена в обычных настройках."
        }
    }

    DisposableEffect(context) {
        tts = TextToSpeech(context) { result ->
            if (result == TextToSpeech.SUCCESS) tts?.language = Locale.getDefault()
        }
        onDispose {
            speechRecognizer?.destroy()
            tts?.stop()
            tts?.shutdown()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startNovaSpeech(context, { speechRecognizer = it }, { voiceListening = it },
            { recognized -> message = (message + " " + recognized).trim() }, { status = it })
        else status = "Для голосового ввода нужно разрешение на микрофон."
    }

    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                status = "Читаю вложение…"
                try {
                    attachment = withContext(Dispatchers.IO) { readAttachment(context, uri) }
                    status = "Файл добавлен: ${attachment?.name}"
                } catch (e: Exception) {
                    status = "Не удалось прочитать файл: ${e.message ?: "ошибка"}"
                }
            }
        }
    }

    val pythonExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-python")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use {
                            it.write(pythonCode.toByteArray(Charsets.UTF_8))
                        } ?: error("Не удалось открыть файл")
                    }
                    status = "Проект экспортирован в Python-файл."
                } catch (e: Exception) {
                    status = "Ошибка экспорта: ${e.message}"
                }
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            try {
                val output = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
                val bytes = output.toByteArray()
                attachment = PickedAttachment(
                    "Фото с камеры.jpg",
                    "image/jpeg",
                    imageBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
                )
                status = "Фото с камеры добавлено."
            } catch (e: Exception) {
                status = "Не удалось обработать фото: ${e.message}"
            }
        }
    }

    val attachmentPreview = remember(attachment?.imageBase64) {
        attachment?.imageBase64?.let { encoded ->
            runCatching {
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }

    val chats = remember {
        mutableStateListOf<ChatSession>().apply {
            addAll(loadChats(prefs))
            if (isEmpty()) add(ChatSession(UUID.randomUUID().toString(), "Новый диалог", emptyList()))
        }
    }
    var selectedChatId by remember { mutableStateOf(chats.first().id) }
    val lines = remember(selectedChatId) {
        mutableStateListOf<ChatLine>().apply {
            addAll(chats.firstOrNull { it.id == selectedChatId }?.lines.orEmpty())
        }
    }

    fun saveCurrentChat() {
        val index = chats.indexOfFirst { it.id == selectedChatId }
        if (index >= 0) {
            val old = chats[index]
            val firstPrompt = lines.firstOrNull { it.role == "user" }?.text
            val title = if (old.title == "Новый диалог" && firstPrompt != null) {
                firstPrompt.replace('\n', ' ').take(32)
            } else old.title
            chats[index] = old.copy(title = title, lines = lines.toList())
            saveChats(prefs, chats.toList())
        }
    }

    fun sendCurrent() {
        val text = message.trim()
        if (text.isEmpty() && attachment == null) return
        if (endpoint.isBlank()) {
            status = "Открой настройки и укажи API endpoint."
            return
        }
        val picked = attachment
        val prompt = buildString {
            append(text.ifBlank { "Проанализируй вложение." })
            if (!picked?.extractedText.isNullOrBlank()) {
                append("\n\nСодержимое документа «${picked?.name}»:\n")
                append(picked?.extractedText)
            }
        }
        val shownText = if (picked == null) prompt else "$prompt\n\n📎 ${picked.name}"
        lines.add(ChatLine("user", shownText, picked?.name))
        val chatIndex = chats.indexOfFirst { it.id == selectedChatId }
        if (chatIndex >= 0) {
            val old = chats[chatIndex]
            val title = if (old.title == "Новый диалог") prompt.replace('\n', ' ').take(32) else old.title
            chats[chatIndex] = old.copy(title = title, lines = lines.toList())
            saveChats(prefs, chats.toList())
        }
        message = ""
        attachment = null
        busy = true
        status = if (picked?.imageBase64 != null) "NOVA анализирует изображение…" else "NOVA готовит ответ…"
        val history = limitContextHistory(lines.dropLast(1).toList())
        val assistantLineIndex = lines.size
        lines.add(ChatLine("assistant", ""))
        scope.launch {
            try {
                val answer = withContext(Dispatchers.IO) {
                    askNova(endpoint, apiKey, model, history, prompt, picked, selectedMode, localMemory) { partial ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            if (assistantLineIndex in lines.indices) {
                                lines[assistantLineIndex] =
                                    lines[assistantLineIndex].copy(text = partial)
                            }
                        }
                    }
                }
                if (assistantLineIndex in lines.indices) {
                    lines[assistantLineIndex] =
                        lines[assistantLineIndex].copy(text = answer)
                }
                saveCurrentChat()
                status = "Ответ получен · $selectedMode"
                if (speakReplies) tts?.speak(answer.take(3500), TextToSpeech.QUEUE_FLUSH, null, "nova_reply")
            } catch (e: Exception) {
                if (assistantLineIndex in lines.indices &&
                    lines[assistantLineIndex].text.isBlank()
                ) {
                    lines.removeAt(assistantLineIndex)
                }
                status = "Ошибка: ${e.message ?: "не удалось подключиться"}"
            } finally {
                busy = false
            }
        }
    }

    val bg = if (darkMode) Brush.verticalGradient(
        listOf(Color(0xFF080B18), Color(0xFF10132A), Color(0xFF080B18))
    ) else Brush.verticalGradient(listOf(Color(0xFFF4F2FF), Color(0xFFEAF4FF)))

    MaterialTheme(
        colorScheme = if (darkMode) darkColorScheme(
            primary = Violet, secondary = Cyan, background = Space,
            surface = Panel, onBackground = Color(0xFFF4F2FF), onSurface = Color(0xFFF4F2FF)
        ) else lightColorScheme(
            primary = Color(0xFF6650A4), secondary = Color(0xFF006B80),
            background = Color(0xFFF4F2FF), surface = Color.White
        )
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("NOVA AI", fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                            Text("ULTIMATE · $selectedMode", color = Muted, fontSize = 10.sp)
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                if (!busy) {
                                    saveCurrentChat()
                                    val newChat = ChatSession(
                                        UUID.randomUUID().toString(),
                                        "Новый диалог",
                                        emptyList()
                                    )
                                    chats.add(0, newChat)
                                    saveChats(prefs, chats)
                                    selectedChatId = newChat.id
                                    chatMenuOpen = false
                                    status = "Создан новый диалог."
                                }
                            },
                            enabled = !busy
                        ) {
                            Text("+ Чат", color = Violet)
                        }
                        Box {
                            TextButton(onClick = { chatMenuOpen = true }) {
                                Text("История ▾", color = Cyan)
                            }
                            DropdownMenu(
                                expanded = chatMenuOpen,
                                onDismissRequest = { chatMenuOpen = false }
                            ) {
                                chats.forEach { chat ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (chat.id == selectedChatId)
                                                    "✓ ${chat.title}"
                                                else chat.title,
                                                maxLines = 1
                                            )
                                        },
                                        onClick = {
                                            if (!busy && chat.id != selectedChatId) {
                                                saveCurrentChat()
                                                selectedChatId = chat.id
                                                chatMenuOpen = false
                                                status = "Открыт диалог: ${chat.title}"
                                            } else {
                                                chatMenuOpen = false
                                            }
                                        },
                                        enabled = !busy
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Удалить текущий диалог") },
                                    enabled = !busy,
                                    onClick = {
                                        val remaining = chats.filterNot {
                                            it.id == selectedChatId
                                        }
                                        val next = remaining.firstOrNull()
                                            ?: ChatSession(
                                                UUID.randomUUID().toString(),
                                                "Новый диалог",
                                                emptyList()
                                            )
                                        chats.clear()
                                        chats.addAll(
                                            if (remaining.isEmpty()) listOf(next)
                                            else remaining
                                        )
                                        saveChats(prefs, chats)
                                        selectedChatId = next.id
                                        chatMenuOpen = false
                                        status = "Диалог удалён."
                                    }
                                )
                            }
                        }
                        TextButton(onClick = { pythonLabOpen = true }) {
                            Text("Python", color = Cyan)
                        }
                        TextButton(onClick = { settingsOpen = true }) {
                            Text("⚙", color = Violet, fontSize = 20.sp)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().background(bg).padding(padding).padding(horizontal = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Режим:", color = Muted, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    Box {
                        OutlinedButton(onClick = { modeMenuOpen = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 5.dp)) {
                            Text(selectedMode, fontSize = 12.sp)
                            Text(" ▾", color = Violet)
                        }
                        DropdownMenu(expanded = modeMenuOpen, onDismissRequest = { modeMenuOpen = false }) {
                            novaModes.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.first) },
                                    onClick = { selectedMode = item.first; modeMenuOpen = false }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { speakReplies = !speakReplies }) {
                        Text(if (speakReplies) "🔊 Озвучка" else "🔇 Без озвучки", fontSize = 11.sp)
                    }
                }

                if (lines.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            NovaOrb(112)
                            Spacer(Modifier.height(20.dp))
                            Text("Привет, я Nova", fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            Text("Твой интеллект. Твоя вселенная.", color = Muted, fontSize = 14.sp)
                            Spacer(Modifier.height(22.dp))
                            Text("Голос · Файлы · Режимы · Анализ", color = Violet, fontSize = 12.sp)
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        items(lines) { line ->
                            val isUser = line.role == "user"
                            Column(
                                Modifier.fillMaxWidth(),
                                horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                            ) {
                                Card(
                                    modifier = Modifier.fillMaxWidth(0.94f).padding(vertical = 5.dp),
                                    shape = RoundedCornerShape(18.dp),
                                    colors = CardDefaults.cardColors(
                                        containerColor = if (isUser) Violet.copy(alpha = 0.18f)
                                        else if (darkMode) Panel else Color.White
                                    )
                                ) {
                                    Column(Modifier.padding(14.dp)) {
                                        Text(
                                            if (isUser) "ВЫ" else "✦ NOVA",
                                            color = if (isUser) Cyan else Violet,
                                            fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        MarkdownContent(line.text)
                                        if (line.attachmentName != null) {
                                            Text("📎 ${line.attachmentName}", color = Muted, fontSize = 11.sp)
                                        }
                                        if (!isUser) {
                                            Row {
                                                TextButton(onClick = { clipboard.setText(AnnotatedString(line.text)) }) {
                                                    Text("Копировать", color = Muted, fontSize = 11.sp)
                                                }
                                                TextButton(onClick = {
                                                    tts?.speak(line.text.take(3500), TextToSpeech.QUEUE_FLUSH, null, "nova_manual")
                                                }) { Text("Озвучить", color = Muted, fontSize = 11.sp) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (busy) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Violet)
                        Spacer(Modifier.width(10.dp))
                        Text("Nova формирует ответ…", color = Muted, fontSize = 12.sp)
                    }
                }
                Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 5.dp, bottom = 6.dp))
                if (attachment != null) {
                    Surface(color = Violet.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (attachmentPreview != null) {
                                Image(
                                    bitmap = attachmentPreview,
                                    contentDescription = "Предпросмотр фото",
                                    modifier = Modifier.size(58.dp)
                                )
                            }
                            Text("📎 ${attachment?.name}", modifier = Modifier.weight(1f), fontSize = 12.sp)
                            TextButton(onClick = { attachment = null }) { Text("Убрать") }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (darkMode) Color(0xFF151D33) else Color.White,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp, top = 5.dp)
                ) {
                    Column(Modifier.padding(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { fileLauncher.launch(arrayOf("image/*", "application/pdf", "text/plain")) }, enabled = !busy) {
                                Text("＋", color = Violet, fontSize = 25.sp)
                            }
                            IconButton(
                                onClick = { cameraLauncher.launch(null) },
                                enabled = !busy
                            ) {
                                Text("📷", fontSize = 20.sp)
                            }
                            OutlinedTextField(
                                value = message,
                                onValueChange = { message = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("Спроси Nova…", color = Muted) },
                                maxLines = 5,
                                shape = RoundedCornerShape(18.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(onSend = { if (!busy) sendCurrent() })
                            )
                            IconButton(onClick = {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    startNovaSpeech(context, { speechRecognizer = it }, { voiceListening = it },
                                        { recognized -> message = (message + " " + recognized).trim() }, { status = it })
                                } else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }, enabled = !busy) {
                                Text(if (voiceListening) "◉" else "🎙", color = if (voiceListening) Cyan else Violet)
                            }
                            Button(
                                onClick = { sendCurrent() },
                                enabled = !busy && (message.isNotBlank() || attachment != null),
                                shape = CircleShape,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(44.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Violet)
                            ) { Text("↑", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }
    }

    if (settingsOpen) {
        AlertDialog(
            onDismissRequest = { settingsOpen = false },
            title = { Text("Настройки NOVA") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("API endpoint", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(endpoint, { endpoint = it }, singleLine = true)
                    Text("Выбор модели", color = Muted, fontSize = 12.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { model = "@cf/zai-org/glm-4.7-flash" },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (model == "@cf/zai-org/glm-4.7-flash") Violet else Panel
                            )
                        ) {
                            Text("Бесплатная", fontSize = 12.sp)
                        }
                        Button(
                            onClick = { model = "@cf/zai-org/glm-5.3" },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (model == "@cf/zai-org/glm-5.3") Violet else Panel
                            )
                        ) {
                            Text("Платная", fontSize = 12.sp)
                        }
                    }
                    Text("ID модели (можно изменить вручную)", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(model, { model = it }, singleLine = true)
                    Text("Токен NOVA Cloud Engine", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = novaCloudToken,
                        onValueChange = { novaCloudToken = it.trim() },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text("Вставь NOVA_APP_TOKEN") }
                    )
                    Text(
                        "Токен хранится отдельно от ключа модели.",
                        color = Muted,
                        fontSize = 11.sp
                    )
                    Text("API key", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(apiKey, { apiKey = it }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                    Text("Ключ хранится в зашифрованном хранилище Android, если оно доступно на устройстве.", color = Muted, fontSize = 11.sp)
                    Text("Локальная память NOVA", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = localMemory,
                        onValueChange = { localMemory = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Например: мои цели, предпочтения и важные сведения…") },
                        minLines = 3,
                        maxLines = 5
                    )
                    Text(
                        if (encryptedStorageAvailable)
                            "Хранится в защищённом хранилище телефона. Передаётся модели вместе с сообщением."
                        else
                            "Защищённое хранилище недоступно: память хранится в обычных настройках. Передаётся модели вместе с сообщением.",
                        color = Muted,
                        fontSize = 11.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Тёмная тема", modifier = Modifier.weight(1f))
                        Switch(checked = darkMode, onCheckedChange = { darkMode = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { settingsOpen = false }) { Text("Готово") }
            }
        )
    }

    if (pythonLabOpen) {
        AlertDialog(
            onDismissRequest = { if (!pythonRunning) pythonLabOpen = false },
            title = { Text("NOVA Python Lab") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        "Python 3.14 · облачное выполнение",
                        color = Cyan,
                        fontSize = 12.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedButton(
                                onClick = { pythonProjectMenuOpen = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(selectedPythonProject, maxLines = 1)
                                Text(" ▼")
                            }
                            DropdownMenu(
                                expanded = pythonProjectMenuOpen,
                                onDismissRequest = { pythonProjectMenuOpen = false }
                            ) {
                                pythonProjects.keys.forEach { projectName ->
                                    DropdownMenuItem(
                                        text = { Text(projectName) },
                                        onClick = {
                                            pythonProjects = pythonProjects +
                                                (selectedPythonProject to pythonCode)
                                            selectedPythonProject = projectName
                                            pythonCode = pythonProjects[projectName] ?: ""
                                            pythonProjectMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        Button(
                            onClick = {
                                pythonProjects = pythonProjects +
                                    (selectedPythonProject to pythonCode)
                                var number = 1
                                var newName = "Проект $number"
                                while (pythonProjects.containsKey(newName)) {
                                    number++
                                    newName = "Проект $number"
                                }
                                pythonProjects = pythonProjects + (newName to "")
                                selectedPythonProject = newName
                                pythonCode = ""
                            }
                        ) {
                            Text("+ Новый")
                        }
                    }
                    Text(
                        "Проекты сохраняются автоматически на телефоне.",
                        color = Color.Gray,
                        fontSize = 11.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        TextButton(onClick = {
                            pythonRenameValue = selectedPythonProject
                            pythonRenameOpen = true
                        }) { Text("Имя") }

                        TextButton(
                            onClick = { pythonDeleteOpen = true },
                            enabled = pythonProjects.size > 1
                        ) { Text("Удалить") }

                        TextButton(onClick = {
                            val safeName = selectedPythonProject
                                .replace(Regex("[^A-Za-z0-9А-Яа-я_-]"), "_")
                                .ifBlank { "nova_project" }
                            pythonExportLauncher.launch("$safeName.py")
                        }) { Text("Экспорт .py") }
                    }

                    Text(
                        "АВТОПРОГРАММИРОВАНИЕ NOVA",
                        color = Cyan,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = pythonPrompt,
                        onValueChange = { pythonPrompt = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Опиши программу своими словами") },
                        placeholder = { Text("Например: калькулятор с историей вычислений") },
                        minLines = 2,
                        maxLines = 4
                    )
                    Button(
                        onClick = {
                            when {
                                endpoint.isBlank() ->
                                    pythonOutput = "Сначала укажи API endpoint в настройках."
                                pythonPrompt.isBlank() ->
                                    pythonOutput = "Опиши задачу для NOVA."
                                pythonGenerating || pythonRunning -> Unit
                                else -> {
                                    pythonGenerating = true
                                    pythonOutput = "NOVA разрабатывает программу…"
                                    scope.launch {
                                        try {
                                            val answer = withContext(Dispatchers.IO) {
                                                askNova(
                                                    endpoint,
                                                    apiKey,
                                                    model,
                                                    emptyList(),
                                                    "Ты профессиональный Python-разработчик. " +
                                                        "Напиши полностью рабочую программу на Python " +
                                                        "по заданию пользователя. Верни код программы. " +
                                                        "Не запускай и не объясняй его. Задание:\n" +
                                                    pythonPrompt,

                                                    null,
                                                    "Программист",
                                                    localMemory
                                                ) { }
                                            }

                                            val fenced = Regex(
                                                "(?is)```(?:python)?\\s*(.*?)```"
                                            ).find(answer)
                                            val code = (fenced?.groupValues?.get(1)
                                                ?: answer).trim()

                                            if (code.isBlank()) {
                                                pythonOutput = "NOVA не вернула код. Уточни задачу."
                                            } else {
                                                pythonPendingCode = code
                                                if (pythonCode.isNotBlank()) {
                                                    pythonReplaceConfirmOpen = true
                                                    pythonOutput =
                                                        "Код готов. Подтверди замену текущего кода."
                                                } else {
                                                    pythonCode = code
                                                    pythonProjects =
                                                        pythonProjects + (selectedPythonProject to code)
                                                    pythonOutput =
                                                        "Код создан. Проверь его перед запуском."
                                                    pythonPrompt = ""
                                                }
                                            }
                                        } catch (e: Exception) {
                                            pythonOutput =
                                                "Ошибка генерации: ${e.message ?: "ошибка API"}"
                                        } finally {
                                            pythonGenerating = false
                                        }
                                    }
                                }
                            }
                        },
                        enabled = !pythonGenerating && !pythonRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (pythonGenerating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("NOVA пишет код…")
                        } else {
                            Text("Создать код с NOVA")
                        }
                    }

                    OutlinedTextField(
                        value = pythonCode,
                        onValueChange = { pythonCode = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Код Python") },
                        minLines = 7,
                        maxLines = 12,
                        textStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp
                        )
                    )
                    OutlinedTextField(
                        value = pythonInput,
                        onValueChange = { pythonInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Ввод для input()") },
                        minLines = 2,
                        maxLines = 4
                    )
                    Button(
                        onClick = {
                            when {
                                novaCloudToken.isBlank() ->
                                    pythonOutput = "Добавь NOVA_APP_TOKEN в настройках."

                                pythonCode.isBlank() ->
                                    pythonOutput = "Введи Python-код."

                                else -> {
                                    pythonRunning = true
                                    pythonOutput = "Выполняю код в облаке…"
                                    scope.launch {
                                        try {
                                            pythonOutput = withContext(Dispatchers.IO) {
                                                runNovaPython(
                                                    novaCloudToken,
                                                    pythonCode,
                                                    pythonInput
                                                )
                                            }
                                        } catch (e: Exception) {
                                            pythonOutput =
                                                "Ошибка: ${e.message ?: "не удалось выполнить код"}"
                                        } finally {
                                            pythonRunning = false
                                        }
                                    }
                                }
                            }
                        },
                        enabled = !pythonRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (pythonRunning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Выполняю…")
                        } else {
                            Text("▶ Запустить Python")
                        }
                    }
                    Text("Результат", fontWeight = FontWeight.Bold, color = Violet)
                    Surface(
                        color = Color(0xFF080B18),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            pythonOutput,
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            color = Color(0xFFB8E6FF),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                    Row {
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(pythonCode))
                            }
                        ) {
                            Text("Копировать код")
                        }
                        TextButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(pythonOutput))
                            }
                        ) {
                            Text("Копировать результат")
                        }
                    }
                    TextButton(
                        onClick = {
                            message =
                                "Проанализируй результат выполнения Python:\n\n$pythonOutput"
                            pythonLabOpen = false
                        }
                    ) {
                        Text("Передать результат в чат NOVA")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { pythonLabOpen = false },
                    enabled = !pythonRunning
                ) {
                    Text("Закрыть")
                }
            }
        )
    }


    if (pythonRenameOpen) {
        AlertDialog(
            onDismissRequest = { pythonRenameOpen = false },
            title = { Text("Переименовать проект") },
            text = {
                OutlinedTextField(
                    value = pythonRenameValue,
                    onValueChange = { pythonRenameValue = it },
                    singleLine = true,
                    label = { Text("Новое название") }
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val newName = pythonRenameValue.trim()
                    when {
                        newName.isBlank() ->
                            status = "Название не может быть пустым."
                        newName != selectedPythonProject &&
                            pythonProjects.containsKey(newName) ->
                            status = "Такой проект уже существует."
                        else -> {
                            val updated = linkedMapOf<String, String>()
                            pythonProjects.forEach { (name, code) ->
                                if (name == selectedPythonProject) {
                                    updated[newName] = pythonCode
                                } else {
                                    updated[name] = code
                                }
                            }
                            pythonProjects = updated
                            selectedPythonProject = newName
                            pythonRenameOpen = false
                        }
                    }
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { pythonRenameOpen = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (pythonDeleteOpen) {
        AlertDialog(
            onDismissRequest = { pythonDeleteOpen = false },
            title = { Text("Удалить проект?") },
            text = { Text("Проект «$selectedPythonProject» будет удалён.") },
            confirmButton = {
                TextButton(onClick = {
                    val remaining = pythonProjects.filterKeys {
                        it != selectedPythonProject
                    }
                    if (remaining.isNotEmpty()) {
                        val next = remaining.keys.first()
                        pythonProjects = remaining
                        selectedPythonProject = next
                        pythonCode = remaining[next] ?: ""
                    }
                    pythonDeleteOpen = false
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { pythonDeleteOpen = false }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (pythonReplaceConfirmOpen) {
        AlertDialog(
            onDismissRequest = { pythonReplaceConfirmOpen = false },
            title = { Text("Заменить код проекта?") },
            text = {
                Text(
                    "Текущий код будет заменён. Если хочешь сохранить его, " +
                    "сначала нажми «Экспорт .py»."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pythonCode = pythonPendingCode
                    pythonProjects =
                        pythonProjects + (selectedPythonProject to pythonPendingCode)
                    pythonPendingCode = ""
                    pythonPrompt = ""
                    pythonReplaceConfirmOpen = false
                    pythonOutput = "Новый код сохранён. Проверь его перед запуском."
                }) { Text("Заменить код") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pythonPendingCode = ""
                    pythonReplaceConfirmOpen = false
                    pythonOutput = "Замена отменена. Старый код сохранён."
                }) { Text("Оставить старый код") }
            }
        )
    }

}

@Composable
private fun MarkdownContent(raw: String) {
    val parts = raw.split("```")
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        parts.forEachIndexed { index, part ->
            if (part.isBlank()) return@forEachIndexed
            if (index % 2 == 1) {
                val code = part.substringAfter('\n', part)
                Surface(color = Color(0xFF080B18), shape = RoundedCornerShape(10.dp)) {
                    Text(
                        code.trimEnd(),
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        color = Color(0xFFB8E6FF),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            } else {
                part.lines().forEach { line ->
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty()) {
                        val display = when {
                            trimmed.startsWith("### ") -> trimmed.removePrefix("### ")
                            trimmed.startsWith("## ") -> trimmed.removePrefix("## ")
                            trimmed.startsWith("# ") -> trimmed.removePrefix("# ")
                            trimmed.startsWith("- ") -> "• " + trimmed.removePrefix("- ")
                            else -> trimmed
                        }
                        Text(
                            display.replace("**", "").replace("`", ""),
                            fontSize = if (trimmed.startsWith("#")) 16.sp else 14.sp,
                            fontWeight = if (trimmed.startsWith("#") || trimmed.startsWith("**")) FontWeight.SemiBold else FontWeight.Normal,
                            lineHeight = 21.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NovaOrb(size: Int) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(
            Brush.radialGradient(listOf(Color(0xFFB8A0FF), Color(0xFF7652E8), Color(0xFF252B68)))
        ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size((size * 0.46f).dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color.White, Cyan.copy(alpha = 0.7f), Violet)))
        )
    }
}

private fun startNovaSpeech(
    context: Context,
    setRecognizer: (SpeechRecognizer) -> Unit,
    setListening: (Boolean) -> Unit,
    onText: (String) -> Unit,
    onStatus: (String) -> Unit
) {
    if (!SpeechRecognizer.isRecognitionAvailable(context)) {
        onStatus("На устройстве недоступно распознавание речи.")
        return
    }
    try {
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        setRecognizer(recognizer)
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { setListening(true); onStatus("Слушаю…") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { setListening(false); onStatus("Обрабатываю речь…") }
            override fun onError(error: Int) {
                setListening(false)
                onStatus("Не удалось распознать речь (код $error). Попробуй ещё раз.")
                recognizer.destroy()
            }
            override fun onResults(results: Bundle?) {
                setListening(false)
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!spoken.isNullOrBlank()) onText(spoken) else onStatus("Речь не распознана.")
                recognizer.destroy()
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
        }
        recognizer.startListening(intent)
    } catch (e: Exception) {
        setListening(false)
        onStatus("Ошибка запуска микрофона: ${e.message}")
    }
}

private fun readAttachment(context: Context, uri: Uri): PickedAttachment {
    val name = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (cursor.moveToFirst() && index >= 0) cursor.getString(index) else null
    } ?: "attachment"
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= 8 * 1024 * 1024) { "Файл больше 8 МБ" }
            output.write(buffer, 0, count)
        }
        output.toByteArray()
    } ?: error("Не удалось открыть файл")
    return when {
        mime.startsWith("image/") -> {
            require(bytes.size <= 5 * 1024 * 1024) { "Изображение больше 5 МБ" }
            PickedAttachment(name, mime, imageBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        mime == "application/pdf" || name.endsWith(".pdf", true) -> {
            PDFBoxResourceLoader.init(context)
            val text = PDDocument.load(bytes).use { document ->
                PDFTextStripper().getText(document).take(45000)
            }
            require(text.isNotBlank()) { "В PDF не найден текст. Возможно, это скан без текстового слоя." }
            PickedAttachment(name, mime, extractedText = text)
        }
        mime.startsWith("text/") || name.endsWith(".txt", true) || name.endsWith(".md", true) || name.endsWith(".csv", true) -> {
            PickedAttachment(name, mime, extractedText = bytes.toString(Charsets.UTF_8).take(45000))
        }
        else -> error("Поддерживаются изображения, PDF и текстовые файлы")
    }
}

private fun limitContextHistory(
    history: List<ChatLine>,
    maxMessages: Int = 24,
    maxChars: Int = 24000
): List<ChatLine> {
    val result = mutableListOf<ChatLine>()
    var totalChars = 0

    for (line in history.asReversed().take(maxMessages)) {
        val remaining = maxChars - totalChars
        if (remaining <= 0) break

        val text = if (line.text.length > remaining) {
            "…[начало старого сообщения сокращено]…\n" +
                line.text.takeLast((remaining - 50).coerceAtLeast(0))
        } else {
            line.text
        }

        result.add(line.copy(text = text))
        totalChars += text.length
    }

    return result.asReversed()
}

private fun askNova(
    endpoint: String,
    key: String,
    model: String,
    history: List<ChatLine>,
    currentPrompt: String,
    attachment: PickedAttachment?,
    mode: String,
    localMemory: String,
    onUpdate: (String) -> Unit
): String {
    val messages = JSONArray()
    val instruction = novaModes.firstOrNull { it.first == mode }?.second
        ?: novaModes.first().second

    val fullInstruction = buildString {
        append(instruction)
        if (localMemory.isNotBlank()) {
            append("\n\nДополнительная локальная память пользователя. Используй её как справочный контекст:\n")
            append(localMemory.take(6000))
        }
    }

    messages.put(JSONObject().put("role", "system").put("content", fullInstruction))

    history.forEach { line ->
        messages.put(JSONObject().put("role", line.role).put("content", line.text))
    }

    val userContent: Any = if (attachment?.imageBase64 != null) {
        JSONArray().apply {
            put(JSONObject().put("type", "text").put("text", currentPrompt))
            put(JSONObject().put("type", "image_url").put(
                "image_url",
                JSONObject().put(
                    "url",
                    "data:${attachment.mime};base64,${attachment.imageBase64}"
                )
            ))
        }
    } else currentPrompt

    messages.put(JSONObject().put("role", "user").put("content", userContent))

    val body = JSONObject()
        .put(
            "model",
            if (attachment?.imageBase64 != null)
                "@cf/qwen/qwen3.8-27b"
            else model
        )
        .put("messages", messages)
        .put("stream", true)
        .toString()

    for (attempt in 0..1) {
        var receivedChunks = false
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 30000
            readTimeout = 180000
            doOutput = true
            doInput = true
            useCaches = false
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "text/event-stream")
            if (key.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $key")
            }
        }

        try {
            conn.outputStream.use {
                it.write(body.toByteArray(Charsets.UTF_8))
                it.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val answer = StringBuilder()

            val rawResponse = stream?.bufferedReader()?.use { reader ->
                val raw = StringBuilder()

                reader.forEachLine { line ->
                    raw.append(line).append('\n')
                    val trimmed = line.trim()

                    if (trimmed.startsWith("data:")) {
                        val data = trimmed.removePrefix("data:").trim()

                        if (data.isNotEmpty() && data != "[DONE]") {
                            try {
                                val delta = JSONObject(data)
                                    .optJSONArray("choices")
                                    ?.optJSONObject(0)
                                    ?.optJSONObject("delta")

                                val content = delta?.opt("content")
                                if (content is String && content.isNotEmpty()) {
                                    answer.append(content)
                                    receivedChunks = true
                                    onUpdate(answer.toString())
                                }
                            } catch (_: Exception) {
                                // Пропускаем служебные SSE-строки.
                            }
                        }
                    }
                }

                raw.toString()
            }.orEmpty()

            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code: ${rawResponse.take(600)}")
            }

            if (receivedChunks) return answer.toString()

            val fallbackAnswer = try {
                JSONObject(rawResponse)
                    .getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
            } catch (_: Exception) {
                throw IllegalStateException(
                    "Сервер не вернул распознанный ответ."
                )
            }

            onUpdate(fallbackAnswer)
            return fallbackAnswer

        } catch (e: java.io.IOException) {
            if (receivedChunks) {
                throw IllegalStateException(
                    "Соединение оборвалось во время ответа. Попробуй отправить сообщение ещё раз.",
                    e
                )
            }

            if (attempt == 0) {
                Thread.sleep(700)
                continue
            }

            throw IllegalStateException(
                "Не удалось получить ответ от сервера после повторной попытки: ${e.message}",
                e
            )
        } finally {
            conn.disconnect()
        }
    }

    throw IllegalStateException("Не удалось получить ответ от NOVA.")
}


private fun runNovaPython(token: String, code: String, input: String): String {
    val connection = (URL(
        "https://" + "nova-code-engine.albertfa68.workers.dev"
    ).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 20000
        readTimeout = 60000
        doOutput = true
        doInput = true
        useCaches = false
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("Accept", "application/json")
        setRequestProperty("X-NOVA-Token", token)
    }

    try {
        val body = JSONObject()
            .put("compiler", "python-3.14")
            .put("code", code)
            .put("input", input)
            .toString()

        connection.outputStream.use {
            it.write(body.toByteArray(Charsets.UTF_8))
        }

        val statusCode = connection.responseCode
        val stream = if (statusCode in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }

        val response = stream?.bufferedReader()?.use { it.readText() }
            ?: "Пустой ответ сервера"

        if (statusCode !in 200..299) {
            throw IllegalStateException(
                "HTTP $statusCode: ${response.take(1500)}"
            )
        }

        return try {
            val json = JSONObject(response)
            val keys = listOf("stdout", "output", "result")
            val output = keys.firstNotNullOfOrNull { key ->
                json.optString(key).takeIf {
                    it.isNotBlank() && it != "null"
                }
            }
            val error = json.optString("stderr")

            if (output != null || error.isNotBlank()) {
                buildString {
                    if (!output.isNullOrBlank()) append(output)
                    if (error.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append("Ошибки:\n")
                        append(error)
                    }
                }
            } else {
                json.toString(2)
            }
        } catch (_: Exception) {
            response
        }
    } finally {
        connection.disconnect()
    }
}

private fun loadChats(prefs: android.content.SharedPreferences): List<ChatSession> {
    return try {
        val array = JSONArray(prefs.getString("chats", "[]"))
        (0 until array.length()).map { i ->
            val chat = array.getJSONObject(i)
            val messages = chat.getJSONArray("lines")
            val lines = (0 until messages.length()).map { j ->
                val item = messages.getJSONObject(j)
                ChatLine(
                    item.getString("role"),
                    item.getString("text"),
                    if (item.has("attachmentName")) item.optString("attachmentName").takeIf { it.isNotBlank() } else null
                )
            }
            ChatSession(chat.getString("id"), chat.getString("title"), lines)
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveChats(prefs: android.content.SharedPreferences, chats: List<ChatSession>) {
    val array = JSONArray()
    chats.forEach { chat ->
        val messages = JSONArray()
        chat.lines.forEach { line ->
            val item = JSONObject().put("role", line.role).put("text", line.text)
            if (!line.attachmentName.isNullOrBlank()) item.put("attachmentName", line.attachmentName)
            messages.put(item)
        }
        array.put(JSONObject().put("id", chat.id).put("title", chat.title).put("lines", messages))
    }
    prefs.edit().putString("chats", array.toString()).apply()
}
