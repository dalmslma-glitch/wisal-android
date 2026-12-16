package com.wisal.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class WisalAiLine(val role: String, val content: String)

@Composable
fun WisalAiAssistantDialog(onDismiss: () -> Unit) {
    val lines = remember { mutableStateListOf<WisalAiLine>() }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🐦", fontSize = 25.sp)
                Column {
                    Text("طائر وصال الذكي", fontWeight = FontWeight.Bold, color = Color(0xFF056B3A))
                    Text("مساعدك التفاعلي", fontSize = 11.sp, color = Color(0xFF667781))
                }
            }
        },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(min = 360.dp, max = 520.dp)) {
                if (lines.isEmpty()) {
                    Text(
                        "مرحباً! أنا طائر وصال. اسألني عن أي شيء، أو اطلب مني مساعدتك في كتابة رسالة أو استخدام التطبيق.",
                        color = Color(0xFF263238),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                    )
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(lines) { line ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = if (line.role == "user") Arrangement.Start else Arrangement.End
                        ) {
                            Surface(
                                color = if (line.role == "user") Color(0xFFE8F5EC) else Color(0xFFF1F3F4),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.widthIn(max = 280.dp)
                            ) {
                                Text(line.content, color = Color(0xFF172126), modifier = Modifier.padding(11.dp), fontSize = 14.sp)
                            }
                        }
                    }
                    if (busy) item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color(0xFF078B48))
                            Text("طائر وصال يفكر…", color = Color(0xFF667781), fontSize = 12.sp)
                        }
                    }
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 2000) draft = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("اكتب سؤالك هنا…", fontSize = 13.sp) },
                        shape = RoundedCornerShape(18.dp),
                        maxLines = 3,
                        enabled = !busy
                    )
                    IconButton(
                        enabled = draft.isNotBlank() && !busy,
                        onClick = {
                            val question = draft.trim()
                            if (question.isNotEmpty()) {
                                draft = ""
                                error = ""
                                val priorHistory = lines.toList()
                                lines.add(WisalAiLine("user", question))
                                busy = true
                                scope.launch {
                                    try {
                                        val reply = askWisalAi(lines.takeLast(8))
                                        lines.add(WisalAiLine("assistant", reply))
                                    } catch (e: Exception) {
                                        if (lines.lastOrNull()?.let { it.role == "user" && it.content == question } == true) {
                                            lines.removeAt(lines.lastIndex)
                                        }
                                        draft = question
                                        error = e.message ?: "تعذر الاتصال بالمساعد حالياً."
                                    } finally {
                                        busy = false
                                    }
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.Send, contentDescription = "إرسال السؤال", tint = Color(0xFF078B48))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
        containerColor = Color.White
    )
}

private suspend fun askWisalAi(history: List<WisalAiLine>): String = withContext(Dispatchers.IO) {
    val user = FirebaseAuth.getInstance().currentUser
        ?: throw IllegalStateException("سجّل الدخول أولاً لاستخدام طائر وصال الذكي.")
    val token = user.getIdToken(false).await().token
        ?: throw IllegalStateException("تعذر التحقق من حسابك. سجّل الدخول مجدداً.")
    val payload = JSONObject().put("messages", JSONArray().apply {
        history.forEach { line ->
            put(JSONObject().put("role", line.role).put("content", line.content))
        }
    })
    val connection = (URL("https://wisal-android.dalmslma.workers.dev/v1/assistant/chat").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 45000
        doOutput = true
        setRequestProperty("Authorization", "Bearer $token")
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }
    try {
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val response = runCatching { JSONObject(responseText) }.getOrElse { JSONObject() }
        if (status !in 200..299) {
            throw IllegalStateException(response.optString("error").ifBlank {
                if (status == 429) "وصل المساعد إلى حد الاستخدام المجاني مؤقتاً. حاول لاحقاً."
                else "تعذر الاتصال بخدمة وصال AI (رمز $status)."
            })
        }
        response.optString("reply").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("وصل رد فارغ من المساعد. حاول مرة أخرى.")
    } finally {
        connection.disconnect()
    }
}
