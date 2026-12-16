package com.novaai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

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
val context = androidx.compose.ui.platform.LocalContext.current
val prefs = remember {
    context.getSharedPreferences("NovaSettings", android.content.Context.MODE_PRIVATE)
}
    var endpoint by remember {
    mutableStateOf(
        prefs.getString("endpoint", "") ?: ""
    )
}
var apiKey by remember {
    mutableStateOf(prefs.getString("apiKey", "") ?: "")
}
var model by remember {
    mutableStateOf(
        prefs.getString("model", "gpt-4o-mini") ?: ""
    )
}
    var message by remember { mutableStateOf("") }
LaunchedEffect(endpoint) {
    prefs.edit().putString("endpoint", endpoint).apply()
}
LaunchedEffect(apiKey) {
    prefs.edit().putString("apiKey", apiKey).apply()
}
LaunchedEffect(model) {
    prefs.edit().putString("model", model).apply()
}
   var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Онлайн: укажи совместимый API и ключ. Офлайн-движок пока не встроен.") }
    val chats = remember {
        mutableStateListOf<ChatSession>().apply {
            addAll(loadChats(prefs))
            if (isEmpty()) add(ChatSession(UUID.randomUUID().toString(), "Новый чат", emptyList()))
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
            val first = lines.firstOrNull { it.role == "user" }?.text
            val title = if (old.title == "Новый чат" && first != null) first.take(32) else old.title
            chats[index] = ChatSession(old.id, title, lines.toList())
            saveChats(prefs, chats.toList())
        }
    }
    val scope = rememberCoroutineScope()

    MaterialTheme {
        Scaffold(topBar = {
            TopAppBar(
                title = { Text("Nova AI") },
                actions = {
                    TextButton(onClick = {
                        if (!busy) {
                            saveCurrentChat()
                            val chat = ChatSession(UUID.randomUUID().toString(), "Новый чат", emptyList())
                            chats.add(chat)
                            saveChats(prefs, chats.toList())
                            selectedChatId = chat.id
                            message = ""
                        }
                    }, enabled = !busy) {
                        Text("Новый чат")
                    }
                }
            )
        }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
                var chatMenuExpanded by remember { mutableStateOf(false) }
                var renameDialogOpen by remember { mutableStateOf(false) }
                var renameText by remember { mutableStateOf("") }

                if (renameDialogOpen) {
                    AlertDialog(
                        onDismissRequest = { renameDialogOpen = false },
                        title = { Text("Переименовать чат") },
                        text = {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                label = { Text("Название чата") },
                                singleLine = true
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val index = chats.indexOfFirst { it.id == selectedChatId }
                                val title = renameText.trim()
                                if (index >= 0 && title.isNotEmpty()) {
                                    val chat = chats[index]
                                    chats[index] = chat.copy(title = title)
                                    saveChats(prefs, chats.toList())
                                }
                                renameDialogOpen = false
                            }) { Text("Сохранить") }
                        },
                        dismissButton = {
                            TextButton(onClick = { renameDialogOpen = false }) {
                                Text("Отмена")
                            }
                        }
                    )
                }

                Text("Твой персональный AI-помощник")
                Box {
                    TextButton(onClick = { chatMenuExpanded = true }) {
                        Text("Чаты: " + (chats.firstOrNull { it.id == selectedChatId }?.title ?: "Новый чат"))
                    }
                    DropdownMenu(
                        expanded = chatMenuExpanded,
                        onDismissRequest = { chatMenuExpanded = false }
                    ) {
                        chats.forEach { chat ->
                            DropdownMenuItem(
                                text = { Text(chat.title) },
                                onClick = {
                                    saveCurrentChat()
                                    selectedChatId = chat.id
                                    chatMenuExpanded = false
                                }
                            )
                        }
                        Divider()
                        DropdownMenuItem(
                            text = { Text("Переименовать выбранный чат") },
                            onClick = {
                                renameText = chats.firstOrNull { it.id == selectedChatId }?.title ?: ""
                                renameDialogOpen = true
                                chatMenuExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Удалить выбранный чат") },
                            onClick = {
                                if (chats.size > 1 && !busy) {
                                    chats.removeAll { it.id == selectedChatId }
                                    val next = chats.first()
                                    selectedChatId = next.id
                                    saveChats(prefs, chats.toList())
                                } else {
                                    status = "Нельзя удалить последний чат или удалить чат во время ответа"
                                }
                                chatMenuExpanded = false
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Очистить сообщения") },
                            onClick = {
                                if (!busy) {
                                    lines.clear()
                                    val index = chats.indexOfFirst { it.id == selectedChatId }
                                    if (index >= 0) {
                                        chats[index] = ChatSession(selectedChatId, "Новый чат", emptyList())
                                        saveChats(prefs, chats.toList())
                                    }
                                }
                                chatMenuExpanded = false
                            }
                        )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(endpoint, { endpoint = it }, label = { Text("API endpoint") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(model, { model = it }, label = { Text("Модель") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(apiKey, { apiKey = it }, label = { Text("API key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                Spacer(Modifier.height(8.dp))
                Text(status, style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(lines) { line ->
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                            Column(Modifier.padding(10.dp)) {
                                Text(if (line.role == "user") "Вы" else "Nova AI", style = MaterialTheme.typography.labelMedium)
                                Text(line.text)
                            }
                        }
                    }
                }
                OutlinedTextField(message, { message = it }, label = { Text("Напиши сообщение") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        val prompt = message.trim()
                        if (prompt.isNotEmpty() && !busy) {
                            lines.add(ChatLine("user", prompt))
                            saveCurrentChat()
                            message = ""; busy = true
                            scope.launch {
                                try {
                                    val answer = withContext(Dispatchers.IO) { askNova(endpoint, apiKey, model, lines.toList()) }
                                    lines.add(ChatLine("assistant", answer))
                                    saveCurrentChat()
                                    status = "Ответ получен"
                                } catch (e: Exception) {
                                    status = "Ошибка: ${e.message ?: "не удалось подключиться"}"
                                } finally { busy = false }
                            }
                        }
                    },
                    enabled = !busy && message.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (busy) "Отправка..." else "Отправить") }
            }
        }
    }
}

private fun askNova(
    endpoint: String,
    key: String,
    model: String,
    history: List<ChatLine>
): String {
    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 20000
        readTimeout = 60000
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
        if (key.isNotBlank()) setRequestProperty("Authorization", "Bearer $key")
    }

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
    val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
    val response = stream.bufferedReader().use { it.readText() }
    if (conn.responseCode !in 200..299) {
        throw IllegalStateException("HTTP ${conn.responseCode}: $response")
    }

    return JSONObject(response).getJSONArray("choices").getJSONObject(0)
        .getJSONObject("message").getString("content")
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
            ChatSession(
                chat.getString("id"),
                chat.getString("title"),
                lines
            )
        }
    } catch (e: Exception) {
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
