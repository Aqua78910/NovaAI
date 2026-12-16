package com.novaai.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private val Space = Color(0xFF080B18)
private val Panel = Color(0xFF11182B)
private val Violet = Color(0xFF9B7BFF)
private val Cyan = Color(0xFF58D9F5)
private val Muted = Color(0xFF9AA7C2)

data class ChatLine(val role: String, val text: String)
data class ChatSession(val id: String, val title: String, val lines: List<ChatLine>)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { NovaApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovaApp() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("NovaSettings", Context.MODE_PRIVATE)
    }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "") ?: "") }
    var apiKey by remember { mutableStateOf(prefs.getString("apiKey", "") ?: "") }
    var model by remember {
        mutableStateOf(prefs.getString("model", "@cf/meta/llama-3.1-8b-instruct-fast") ?: "")
    }
    var darkMode by remember { mutableStateOf(prefs.getBoolean("darkMode", true)) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Готов к работе. Настрой API, чтобы начать диалог.") }
    var settingsOpen by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }
    var renameValue by remember { mutableStateOf("") }

    LaunchedEffect(endpoint) { prefs.edit().putString("endpoint", endpoint).apply() }
    LaunchedEffect(apiKey) { prefs.edit().putString("apiKey", apiKey).apply() }
    LaunchedEffect(model) { prefs.edit().putString("model", model).apply() }
    LaunchedEffect(darkMode) { prefs.edit().putBoolean("darkMode", darkMode).apply() }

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
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current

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

    val bg = if (darkMode) Brush.verticalGradient(
        listOf(Color(0xFF080B18), Color(0xFF10132A), Color(0xFF080B18))
    ) else Brush.verticalGradient(listOf(Color(0xFFF4F2FF), Color(0xFFEAF4FF)))

    MaterialTheme(
        colorScheme = if (darkMode) darkColorScheme(
            primary = Violet, secondary = Cyan, background = Space,
            surface = Panel, onBackground = Color(0xFFF4F2FF),
            onSurface = Color(0xFFF4F2FF)
        ) else lightColorScheme(
            primary = Color(0xFF6650A4), secondary = Color(0xFF006B80),
            background = Color(0xFFF4F2FF), surface = Color.White
        )
    ) {
        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.fillMaxHeight().width(300.dp),
                    drawerContainerColor = if (darkMode) Color(0xFF0D1224) else Color(0xFFF8F6FF)
                ) {
                    Spacer(Modifier.height(18.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        NovaOrb(48)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("NOVA AI", fontWeight = FontWeight.Black, fontSize = 20.sp)
                            Text("COSMIC EDITION", color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = {
                            if (!busy) {
                                saveCurrentChat()
                                val fresh = ChatSession(UUID.randomUUID().toString(), "Новый диалог", emptyList())
                                chats.add(0, fresh)
                                saveChats(prefs, chats.toList())
                                selectedChatId = fresh.id
                                message = ""
                                status = "Новый диалог"
                                scope.launch { drawerState.close() }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Violet)
                    ) { Text("＋  Новый диалог") }
                    Text(
                        "ИСТОРИЯ",
                        modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 8.dp),
                        color = Muted, fontSize = 11.sp, letterSpacing = 2.sp
                    )
                    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                        items(chats, key = { it.id }) { chat ->
                            val selected = chat.id == selectedChatId
                            Row(
                                Modifier.fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) Violet.copy(alpha = 0.18f) else Color.Transparent)
                                    .clickable {
                                        saveCurrentChat()
                                        selectedChatId = chat.id
                                        scope.launch { drawerState.close() }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("✦", color = Violet)
                                Spacer(Modifier.width(10.dp))
                                Text(chat.title, maxLines = 1, modifier = Modifier.weight(1f), fontSize = 14.sp)
                            }
                        }
                    }
                    HorizontalDivider(color = Muted.copy(alpha = 0.2f))
                    NavigationDrawerItem(
                        label = { Text("Настройки") },
                        selected = false,
                        onClick = {
                            settingsOpen = true
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(10.dp)
                    )
                    NavigationDrawerItem(
                        label = { Text(if (darkMode) "Светлая тема" else "Тёмная тема") },
                        selected = false,
                        onClick = { darkMode = !darkMode },
                        modifier = Modifier.padding(horizontal = 10.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text("NOVA AI", fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                                Text("Your cosmic assistant", color = Muted, fontSize = 10.sp)
                            }
                        },
                        navigationIcon = {
                            TextButton(onClick = { scope.launch { drawerState.open() } }) {
                                Text("☰", fontSize = 22.sp, color = Violet)
                            }
                        },
                        actions = {
                            TextButton(onClick = { settingsOpen = true }) {
                                Text("⚙", fontSize = 20.sp, color = Violet)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                    )
                }
            ) { padding ->
                Column(
                    Modifier.fillMaxSize().background(bg).padding(padding).padding(horizontal = 14.dp)
                ) {
                    if (lines.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                NovaOrb(112)
                                Spacer(Modifier.height(22.dp))
                                Text("Привет, я Nova", fontSize = 27.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(7.dp))
                                Text(
                                    "Твой интеллект. Твоя вселенная.",
                                    color = Muted, fontSize = 14.sp
                                )
                                Spacer(Modifier.height(26.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    SuggestionChip("Идеи")
                                    SuggestionChip("Обучение")
                                    SuggestionChip("Код")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = listState,
                            contentPadding = PaddingValues(vertical = 12.dp)
                        ) {
                            items(lines) { line ->
                                val isUser = line.role == "user"
                                Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = if (isUser) Alignment.End else Alignment.Start
                                ) {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(0.92f).padding(vertical = 5.dp),
                                        shape = RoundedCornerShape(
                                            topStart = 18.dp, topEnd = 18.dp,
                                            bottomStart = if (isUser) 18.dp else 5.dp,
                                            bottomEnd = if (isUser) 5.dp else 18.dp
                                        ),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isUser) Violet.copy(alpha = if (darkMode) 0.22f else 0.12f)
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
                                            Text(line.text, fontSize = 15.sp, lineHeight = 22.sp)
                                            if (!isUser) {
                                                TextButton(
                                                    onClick = { clipboard.setText(AnnotatedString(line.text)) },
                                                    contentPadding = PaddingValues(top = 5.dp)
                                                ) { Text("Копировать", color = Muted, fontSize = 11.sp) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (busy) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Violet)
                            Spacer(Modifier.width(10.dp))
                            Text("Nova формирует ответ…", color = Muted, fontSize = 12.sp)
                        }
                    }
                    Text(status, color = Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 5.dp, bottom = 6.dp))
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = if (darkMode) Color(0xFF151D33) else Color.White,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                    ) {
                        Row(
                            Modifier.padding(start = 14.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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
                                keyboardActions = KeyboardActions(onSend = {
                                    if (!busy && message.isNotBlank()) {
                                        sendMessage(
                                            message, lines, endpoint, apiKey, model,
                                            { message = it }, { busy = it }, { status = it },
                                            { saveCurrentChat() }, scope
                                        )
                                    }
                                })
                            )
                            Spacer(Modifier.width(5.dp))
                            Button(
                                onClick = {
                                    sendMessage(
                                        message, lines, endpoint, apiKey, model,
                                        { message = it }, { busy = it }, { status = it },
                                        { saveCurrentChat() }, scope
                                    )
                                },
                                enabled = !busy && message.isNotBlank(),
                                shape = CircleShape,
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(46.dp),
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
            title = { Text("Настройки Nova") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("API endpoint", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(endpoint, { endpoint = it }, singleLine = true)
                    Text("Модель", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(model, { model = it }, singleLine = true)
                    Text("API key", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        apiKey, { apiKey = it }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Text(
                        "Ключ хранится в приватных настройках приложения. В этой версии он ещё не зашифрован.",
                        color = Muted, fontSize = 11.sp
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

    if (renameOpen) {
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text("Переименовать диалог") },
            text = {
                OutlinedTextField(renameValue, { renameValue = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val index = chats.indexOfFirst { it.id == selectedChatId }
                    if (index >= 0 && renameValue.isNotBlank()) {
                        chats[index] = chats[index].copy(title = renameValue.trim())
                        saveChats(prefs, chats.toList())
                    }
                    renameOpen = false
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { renameOpen = false }) { Text("Отмена") }
            }
        )
    }
}


@Composable
private fun NovaOrb(size: Int) {
    Box(
        Modifier.size(size.dp)
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    listOf(Color(0xFFB8A0FF), Color(0xFF7652E8), Color(0xFF252B68))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size((size * 0.46f).dp).clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color.White, Cyan.copy(alpha = 0.7f), Violet)))
        )
    }
}

@Composable
private fun SuggestionChip(label: String) {
    Surface(
        color = Violet.copy(alpha = 0.12f),
        shape = RoundedCornerShape(50),
        border = androidx.compose.foundation.BorderStroke(1.dp, Violet.copy(alpha = 0.35f))
    ) {
        Text(label, Modifier.padding(horizontal = 13.dp, vertical = 8.dp), color = Violet, fontSize = 12.sp)
    }
}

private fun sendMessage(
    raw: String,
    lines: MutableList<ChatLine>,
    endpoint: String,
    apiKey: String,
    model: String,
    setMessage: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    setStatus: (String) -> Unit,
    save: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope
) {
    val prompt = raw.trim()
    if (prompt.isEmpty()) return
    if (endpoint.isBlank()) {
        setStatus("Открой настройки и укажи API endpoint.")
        return
    }
    if (model.isBlank()) {
        setStatus("Укажи название модели в настройках.")
        return
    }
    lines.add(ChatLine("user", prompt))
    save()
    setMessage("")
    setBusy(true)
    setStatus("Отправка запроса…")
    scope.launch {
        try {
            val snapshot = lines.toList()
            val answer = withContext(Dispatchers.IO) {
                askNova(endpoint, apiKey, model, snapshot)
            }
            lines.add(ChatLine("assistant", answer))
            save()
            setStatus("Ответ получен")
        } catch (e: Exception) {
            setStatus("Ошибка: ${e.message ?: "не удалось подключиться"}")
        } finally {
            setBusy(false)
        }
    }
}

private fun askNova(
    endpoint: String,
    key: String,
    model: String,
    history: List<ChatLine>
): String {
    val url = URL(endpoint)
    val conn = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 20000
        readTimeout = 60000
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        if (key.isNotBlank()) setRequestProperty("Authorization", "Bearer $key")
    }
    try {
        val messages = JSONArray()
        history.forEach { line ->
            messages.put(JSONObject().apply {
                put("role", line.role)
                put("content", line.text)
            })
        }
        val body = JSONObject().apply {
            put("model", model)
            put("messages", messages)
        }.toString()
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("HTTP $code: ${response.take(700)}")
        }
        val root = JSONObject(response)
        return root.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    } finally {
        conn.disconnect()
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
                ChatLine(item.getString("role"), item.getString("text"))
            }
            ChatSession(chat.getString("id"), chat.getString("title"), lines)
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun saveChats(
    prefs: android.content.SharedPreferences,
    chats: List<ChatSession>
) {
    val array = JSONArray()
    chats.forEach { chat ->
        val messages = JSONArray()
        chat.lines.forEach { line ->
            messages.put(JSONObject().apply {
                put("role", line.role)
                put("text", line.text)
            })
        }
        array.put(JSONObject().apply {
            put("id", chat.id)
            put("title", chat.title)
            put("lines", messages)
        })
    }
    prefs.edit().putString("chats", array.toString()).apply()
}
