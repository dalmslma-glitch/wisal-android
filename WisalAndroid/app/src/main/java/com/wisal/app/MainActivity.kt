package com.wisal.app

import android.os.Bundle
import android.media.MediaRecorder
import android.media.MediaPlayer
import android.net.Uri
import java.io.File
import android.content.Intent
import android.provider.OpenableColumns
import android.provider.ContactsContract
import android.Manifest
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import android.widget.Toast
import android.widget.VideoView
import android.widget.MediaController
import android.os.Build
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import java.net.URL
import org.jitsi.meet.sdk.JitsiMeetActivity
import org.jitsi.meet.sdk.JitsiMeetConferenceOptions
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.paint
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import coil.ImageLoader
import coil.request.ImageRequest
import coil.compose.AsyncImage
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.CornerRadius
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.tasks.await
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging

private val Navy = Color(0xFF056B3A)
private val Navy2 = Color(0xFF078B48)
private val Gold = Color(0xFF19B85A)
// Keep the primary app surfaces crisp white to match the refreshed WISAL reference UI.
private val Cream = Color.White
private val Ink = Color(0xFF111B21)
private val Muted = Color(0xFF667781)
private val Panel = Color.White
private val ChatWallpapers = listOf(
    Color.White, Color(0xFFF4FBF6), Color(0xFFFFFBF7),
    Color(0xFFF3F5FA), Color(0xFFFFF1F5), Color(0xFFF4F7FF),
    Color(0xFF071522), Color(0xFF11152A), Color(0xFFF3EBDD)
)
private val WallpaperNames = listOf("أبيض هادئ", "أخضر لطيف", "دفء", "ضبابي", "وردي", "أزرق", "فضاء ونجوم", "مجرات", "طيور ورسائل")

data class Person(val name: String, val message: String, val time: String, val initials: String, val unread: Int = 0, val uid: String? = null, val photoUrl: String = "", val phoneNumber: String = "")
data class PhoneContact(val name: String, val number: String)

private fun downloadWisalMedia(
    context: android.content.Context,
    mediaUrl: String,
    fileName: String,
    onError: (String) -> Unit
) {
    val parsed = Uri.parse(mediaUrl)
    if (parsed.scheme != "https" || parsed.host != "wisal-android.dalmslma.workers.dev") {
        onError("رابط الملف غير صالح.")
        return
    }
    val user = FirebaseAuth.getInstance().currentUser
    if (user == null) {
        onError("سجّل الدخول أولاً لتنزيل الملف.")
        return
    }
    user.getIdToken(false).addOnSuccessListener { result ->
        val token = result.token
        if (token.isNullOrBlank()) {
            onError("تعذر التحقق من الحساب لتنزيل الملف.")
            return@addOnSuccessListener
        }
        runCatching {
            val safeName = fileName.ifBlank { "wisal-file" }
                .replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
            val request = android.app.DownloadManager.Request(parsed)
                .addRequestHeader("Authorization", "Bearer $token")
                .setTitle(safeName)
                .setDescription("تنزيل ملف من وصال")
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(false)
                .setDestinationInExternalFilesDir(
                    context,
                    android.os.Environment.DIRECTORY_DOWNLOADS,
                    safeName
                )
            val manager = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
            manager.enqueue(request)
            Toast.makeText(context, "بدأ تنزيل الملف. ستجد إشعاراً عند اكتماله.", Toast.LENGTH_LONG).show()
        }.onFailure {
            onError(it.localizedMessage ?: "تعذر بدء تنزيل الملف.")
        }
    }.addOnFailureListener {
        onError(it.localizedMessage ?: "تعذر التحقق من الحساب لتنزيل الملف.")
    }
}
data class WisalNotificationTarget(
    val type: String,
    val chatId: String = "",
    val groupId: String = "",
    val senderUid: String = ""
)
private val people = listOf(
    Person("أحمد محمد", "السلام عليكم، كيف حالك؟", "٩:٤٢ م", "أم", 2),
    Person("سارة", "أرسلت صورة", "٨:١٥ م", "س"),
    Person("مجموعة الأصدقاء", "علي: نلتقي غداً إن شاء الله", "٧:٥٠ م", "أص", 4),
    Person("خالد", "شكراً لك 🌟", "٦:٣٠ م", "خ")
)

class MainActivity : ComponentActivity() {
    private val pushNotificationTarget = mutableStateOf<WisalNotificationTarget?>(null)
    private var activityStarted = false
    private val presenceAuthListener = FirebaseAuth.AuthStateListener { auth ->
        if (activityStarted && auth.currentUser != null) {
            updateMyPresence(true)
        }
    }

    private fun readNotificationTarget(source: Intent?): WisalNotificationTarget? {
        // Custom foreground notification extras are prefixed; FCM's automatic
        // background notification uses the original data keys.
        val type = source?.getStringExtra("wisal_notification_type")
            ?.takeIf { it.isNotBlank() }
            ?: source?.getStringExtra("type").orEmpty()
        if (type == "chat_message") {
            val senderUid = source?.getStringExtra("wisal_notification_sender_uid")
                ?.takeIf { it.isNotBlank() }
                ?: source?.getStringExtra("senderUid").orEmpty()
            if (senderUid.isNotBlank()) {
                return WisalNotificationTarget(
                    type = type,
                    chatId = source?.getStringExtra("wisal_notification_chat_id")
                        ?.takeIf { it.isNotBlank() }
                        ?: source?.getStringExtra("chatId").orEmpty(),
                    senderUid = senderUid
                )
            }
        }
        if (type == "group_message") {
            val groupId = source?.getStringExtra("wisal_notification_group_id")
                ?.takeIf { it.isNotBlank() }
                ?: source?.getStringExtra("groupId").orEmpty()
            if (groupId.isNotBlank()) return WisalNotificationTarget(type = type, groupId = groupId)
        }
        return null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pushNotificationTarget.value = readNotificationTarget(intent)
    }

    private fun updateMyPresence(isOnline: Boolean) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val values = mutableMapOf<String, Any>(
            "uid" to uid,
            "isOnline" to isOnline
        )
        if (!isOnline) {
            values["lastSeenAt"] = com.google.firebase.firestore.FieldValue.serverTimestamp()
        }
        com.google.firebase.firestore.FirebaseFirestore.getInstance()
            .collection("publicProfiles").document(uid)
            .set(values, com.google.firebase.firestore.SetOptions.merge())
            .addOnFailureListener {
                android.util.Log.w("WISAL_PRESENCE", "Unable to update presence.", it)
            }
    }

    override fun onStart() {
        super.onStart()
        activityStarted = true
        FirebaseAuth.getInstance().addAuthStateListener(presenceAuthListener)
        updateMyPresence(true)
    }

    override fun onStop() {
        activityStarted = false
        updateMyPresence(false)
        FirebaseAuth.getInstance().removeAuthStateListener(presenceAuthListener)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        WisalCalls.finishActiveCallOnReturn()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pushNotificationTarget.value = readNotificationTarget(intent)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        // Keep Android system status/navigation bars visually separate from WISAL content.
        window.statusBarColor = android.graphics.Color.WHITE
        window.navigationBarColor = android.graphics.Color.WHITE
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 901)
        }
        setContent {
            var signedIn by remember { mutableStateOf(FirebaseAuth.getInstance().currentUser != null) }
            LaunchedEffect(signedIn) {
                if (signedIn) {
                    val currentUid = FirebaseAuth.getInstance().currentUser?.uid
                    if (currentUid != null) {
                        com.google.firebase.messaging.FirebaseMessaging.getInstance().token
                            .addOnSuccessListener { token ->
                                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                                    .collection("users").document(currentUid)
                                    .set(mapOf("uid" to currentUid, "fcmToken" to token),
                                        com.google.firebase.firestore.SetOptions.merge())
                            }
                    }
                    WisalMessaging.saveMyProfile(onResult = { success, error ->
                        val message = if (success) {
                            "تم حفظ حسابك في وصال بنجاح."
                        } else {
                            "تعذر حفظ حسابك: ${error ?: "خطأ غير معروف"}"
                        }
                        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
                    })
                }
            }
            if (signedIn) {
                IncomingCallHost()
                WisalApp(
                    onSignOut = { FirebaseAuth.getInstance().signOut(); signedIn = false },
                    notificationTarget = pushNotificationTarget.value,
                    onNotificationHandled = { pushNotificationTarget.value = null }
                )
            } else WisalAuthScreen(onSignedIn = { signedIn = true })
        }
    }
}

@Composable
private fun IncomingCallHost() {
    val context = LocalContext.current
    val myUid = FirebaseAuth.getInstance().currentUser?.uid
    var incoming by remember(myUid) { mutableStateOf<WisalCall?>(null) }
    var pendingAccept by remember { mutableStateOf<WisalCall?>(null) }
    var callError by remember { mutableStateOf("") }
    val launchCall: (WisalCall) -> Unit = { call ->
        try {
            val options = JitsiMeetConferenceOptions.Builder()
                .setServerURL(URL("https://meet.jit.si"))
                .setRoom(call.room)
                .setAudioOnly(call.type == "audio")
                .setAudioMuted(false)
                .setVideoMuted(call.type == "audio")
                .setFeatureFlag("welcomepage.enabled", false)
                .setConfigOverride("requireDisplayName", true)
                .build()
            WisalCalls.markActiveCall(call.id)
            JitsiMeetActivity.launch(context, options)
        } catch (error: Exception) {
            WisalCalls.updateStatus(call.id, "missed")
            callError = error.localizedMessage ?: "تعذر فتح شاشة المكالمة."
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val call = pendingAccept
        val required = if (call?.type == "video") listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else listOf(Manifest.permission.RECORD_AUDIO)
        if (call != null && required.all { grants[it] == true }) {
            WisalCalls.updateStatus(call.id, "accepted") { ok, problem ->
                if (ok) launchCall(call) else callError = problem ?: "تعذر قبول المكالمة."
            }
        } else if (call != null) {
            WisalCalls.updateStatus(call.id, "rejected")
            callError = "يلزم السماح للميكروفون والكاميرا لقبول المكالمة."
        }
        pendingAccept = null
    }
    DisposableEffect(myUid) {
        if (myUid == null) {
            onDispose { }
        } else {
            val registration = WisalCalls.observeIncoming(
                onCall = { call -> incoming = call },
                onError = { callError = it }
            )
            onDispose { registration?.remove() }
        }
    }
    incoming?.let { call ->
        AlertDialog(
            onDismissRequest = { WisalCalls.updateStatus(call.id, "rejected"); incoming = null },
            title = { Text(if (call.type == "video") "مكالمة فيديو واردة" else "مكالمة صوتية واردة") },
            text = { Text("لديك اتصال وارد عبر وصال.") },
            confirmButton = {
                TextButton(onClick = {
                    incoming = null
                    pendingAccept = call
                    val required = if (call.type == "video") arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                        else arrayOf(Manifest.permission.RECORD_AUDIO)
                    val missing = required.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
                    if (missing.isEmpty()) {
                        WisalCalls.updateStatus(call.id, "accepted") { ok, problem ->
                            if (ok) launchCall(call) else callError = problem ?: "تعذر قبول المكالمة."
                        }
                        pendingAccept = null
                    } else permissionLauncher.launch(missing.toTypedArray())
                }) { Text("قبول") }
            },
            dismissButton = {
                TextButton(onClick = { WisalCalls.updateStatus(call.id, "rejected"); incoming = null }) { Text("رفض") }
            }
        )
    }
    if (callError.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { callError = "" },
            title = { Text("وصال") },
            text = { Text(callError) },
            confirmButton = { TextButton(onClick = { callError = "" }) { Text("حسناً") } }
        )
    }
}

@Composable
fun WisalApp(
    onSignOut: () -> Unit,
    notificationTarget: WisalNotificationTarget? = null,
    onNotificationHandled: () -> Unit = {}
) {
    val context = LocalContext.current
    val settingsPrefs = remember(context) { context.getSharedPreferences("wisal_settings", 0) }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    var darkMode by remember { mutableStateOf(settingsPrefs.getBoolean("dark_mode", systemDark)) }
    var tab by remember { mutableStateOf("الدردشات") }
    var selected by remember { mutableStateOf<Person?>(null) }
    var selectedGroup by remember { mutableStateOf<WisalGroup?>(null) }
    var showSplash by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    LaunchedEffect(notificationTarget) {
        val target = notificationTarget ?: return@LaunchedEffect
        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
        try {
            when (target.type) {
                "chat_message" -> {
                    val snap = db.collection("publicProfiles").document(target.senderUid).get().await()
                    val profile = snap.toObject(WisalPublicProfile::class.java)
                    val name = profile?.displayName?.ifBlank { "مستخدم وصال" } ?: "مستخدم وصال"
                    selected = Person(
                        name, "لديك رسالة جديدة", "", name.take(2),
                        uid = target.senderUid, photoUrl = profile?.photoUrl.orEmpty()
                    )
                    tab = "الدردشات"
                }
                "group_message" -> {
                    val snap = db.collection("groups").document(target.groupId).get().await()
                    val group = snap.toObject(WisalGroup::class.java)?.copy(id = target.groupId)
                    val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                    if (group != null && myUid in group.members) {
                        selectedGroup = group
                        tab = "المجموعات"
                    } else {
                        Toast.makeText(context, "لم تعد عضواً في هذه المجموعة.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Toast.makeText(context, error.localizedMessage ?: "تعذر فتح المحادثة من الإشعار.", Toast.LENGTH_LONG).show()
        } finally {
            if (notificationTarget == target) onNotificationHandled()
        }
    }
    LaunchedEffect(Unit) { delay(1600); showSplash = false }
    var showWisalAi by remember { mutableStateOf(false) }
    BackHandler(enabled = selected != null || selectedGroup != null || showSettings || showWisalAi) {
        when {
            showWisalAi -> showWisalAi = false
            showSettings -> showSettings = false
            selected != null -> selected = null
            selectedGroup != null -> selectedGroup = null
        }
    }
    val wisalColors = if (darkMode) darkColorScheme(primary = Color(0xFF45C879), secondary = Color(0xFF8DE3A9), background = Color(0xFF101A16), surface = Color(0xFF17231D), onSurface = Color(0xFFE8F1EC), onPrimary = Color(0xFF062B16), surfaceVariant = Color(0xFF24352B), onSurfaceVariant = Color(0xFFB3C4B8)) else lightColorScheme(primary = Color(0xFF078B48), secondary = Color(0xFF19B85A), background = Color(0xFFF7FAF8), surface = Color.White, onSurface = Color(0xFF17231D), onPrimary = Color.White, surfaceVariant = Color(0xFFEAF4ED), onSurfaceVariant = Color(0xFF64756B))
    MaterialTheme(colorScheme = wisalColors) {
        CompositionLocalProvider(LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            if (showSplash) {
                Box(Modifier.fillMaxSize().background(Color.White)) {
                    WisalAnimatedSplash()
                }
            } else if (selected != null) {
                ChatScreen(person = selected!!, onBack = { selected = null })
            } else if (selectedGroup != null) {
                GroupChatScreen(group = selectedGroup!!, onBack = { selectedGroup = null })
            } else {
                Scaffold(
                    floatingActionButton = {
                        FloatingActionButton(
                            onClick = { showWisalAi = true },
                            containerColor = Gold,
                            contentColor = Color.White
                        ) { Text("🐦", fontSize = 22.sp) }
                    },
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(modifier = Modifier.navigationBarsPadding(), containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface) {
                            val tabs = listOf(
                                "الدردشات" to Icons.Default.ChatBubble,
                                "الحالات" to Icons.Default.Circle,
                                "المجموعات" to Icons.Default.Groups,
                                "جهات الاتصال" to Icons.Default.Contacts,
                                "حسابي" to Icons.Default.Person
                            )
                            tabs.forEach { (label, icon) ->
                                NavigationBarItem(
                                    selected = tab == label,
                                    onClick = { tab = label },
                                    icon = { Icon(icon, contentDescription = label) },
                                    label = { Text(label, fontSize = 10.sp) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        indicatorColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                )
                            }
                        }
                    }
                ) { padding ->
                    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(padding)) {
                        Header(tab, onSearchClick = { tab = "البحث عن مستخدم" }, onMenuClick = { showSettings = true }, darkMode = darkMode, onToggleTheme = { darkMode = !darkMode; settingsPrefs.edit().putBoolean("dark_mode", darkMode).apply() })
                        when (tab) {
                            "البحث عن مستخدم" -> SearchUsersPage(onOpen = { selected = it })
                            "الدردشات" -> Chats { selected = it }
                            "الحالات" -> StatusPage()
                            "المجموعات" -> GroupsPage(onOpen = { selectedGroup = it })
                            "جهات الاتصال" -> ContactsPage { selected = it }
                            else -> ProfilePage()
                        }
                    }
                }
                if (showSettings) WisalSettingsDialog(onDismiss = { showSettings = false }, onSignOut = onSignOut)
                if (showWisalAi) WisalAiAssistantDialog(onDismiss = { showWisalAi = false })
            }
        }
    }
}

@Composable
fun Header(title: String, onSearchClick: () -> Unit, onMenuClick: () -> Unit, darkMode: Boolean, onToggleTheme: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).animateContentSize().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = MaterialTheme.colorScheme.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("WISAL  •  تواصل أقرب", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
        IconButton(onClick = onToggleTheme) { Icon(if (darkMode) Icons.Default.LightMode else Icons.Default.DarkMode, contentDescription = if (darkMode) "الوضع النهاري" else "الوضع الليلي", tint = MaterialTheme.colorScheme.primary) }
        IconButton(onClick = onSearchClick) { Icon(Icons.Default.Search, "بحث", tint = MaterialTheme.colorScheme.onSurface) }
        IconButton(onClick = onMenuClick) { Icon(Icons.Default.MoreVert, "المزيد", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun Chats(onOpen: (Person) -> Unit) {
    var query by remember { mutableStateOf("") }
    var conversations by remember { mutableStateOf(emptyList<Person>()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    DisposableEffect(Unit) {
        val stop = WisalMessaging.observeMyChatPreviews({ previews ->
            if (previews.isEmpty()) {
                conversations = emptyList()
                loading = false
            } else {
                loading = true
                error = ""
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                val previewByUid = previews.associateBy { it.otherUid }
                val chunks = previews.map { it.otherUid }.distinct().chunked(30)
                val resolved = linkedMapOf<String, Person>()
                var remaining = chunks.size
                var firstFailure: String? = null

                chunks.forEach { uidChunk ->
                    db.collection("publicProfiles")
                        .whereIn(com.google.firebase.firestore.FieldPath.documentId(), uidChunk)
                        .get()
                        .addOnSuccessListener { snapshot ->
                            snapshot.documents.forEach { document ->
                                val preview = previewByUid[document.id]
                                val user = document.toObject(WisalPublicProfile::class.java)
                                if (preview != null && user != null) {
                                    val name = user.displayName.ifBlank { "مستخدم وصال" }
                                    resolved[document.id] = Person(
                                        name,
                                        preview.lastMessage.ifBlank { "ابدأ المحادثة الآن" },
                                        preview.time,
                                        name.take(2),
                                        uid = document.id,
                                        photoUrl = user.photoUrl
                                    )
                                }
                            }
                            remaining -= 1
                            if (remaining == 0) {
                                conversations = previews.mapNotNull { resolved[it.otherUid] }
                                loading = false
                            }
                        }
                        .addOnFailureListener { failure ->
                            if (firstFailure == null) {
                                firstFailure = failure.localizedMessage ?: "تعذر تحميل بعض الحسابات."
                            }
                            remaining -= 1
                            if (remaining == 0) {
                                conversations = previews.mapNotNull { resolved[it.otherUid] }
                                error = firstFailure.orEmpty()
                                loading = false
                            }
                        }
                }
            }
        }, { problem ->
            error = problem
            loading = false
        })
        onDispose { stop() }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            placeholder = { Text("بحث عن الأشخاص أو الرسائل", color = Muted) },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Gold) },
            shape = RoundedCornerShape(22.dp), singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = MaterialTheme.colorScheme.onSurface, unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                focusedBorderColor = MaterialTheme.colorScheme.primary, unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                cursorColor = MaterialTheme.colorScheme.primary
            )
        )
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Gold)
            }
            conversations.isEmpty() -> Text(
                "لا توجد محادثات بعد. افتح جهات اتصال هاتفك وادعُ أصدقاءك إلى وصال.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(20.dp)
            )
            else -> LazyColumn {
                items(conversations.filter { it.name.contains(query, ignoreCase = true) }, key = { it.uid.orEmpty() }) { person ->
                    ChatRow(person, onClick = { onOpen(person) })
                    HorizontalDivider(color = Color(0xFFE5EEE8), thickness = 0.7.dp)
                }
            }
        }
    }
}

@Composable
fun StatusStrip() {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp)) {
        Text("الحالات", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf("أنت", "Menna", "Shaker", "Sohaila", "محمد").forEachIndexed { index, label ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(54.dp)) {
                    Box(Modifier.size(50.dp).background(Gold, CircleShape).padding(2.dp), contentAlignment = Alignment.Center) {
                        if (index == 0) Text("+", color = Gold, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        else WisalPosterImage(listOf("AVATAR_MARYAM", "AVATAR_SAIF", "AVATAR_AHMED", "AVATAR_LINA")[index - 1], Modifier.fillMaxSize().clip(CircleShape), ContentScale.Crop)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(label, color = Color.LightGray, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun ChatRow(person: Person, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().animateContentSize().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarFor(person.name, 44, person.photoUrl)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(person.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(person.message, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, maxLines = 1)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(person.time, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
            if (person.unread > 0) {
                Spacer(Modifier.height(5.dp))
                Box(Modifier.background(Gold, CircleShape).size(22.dp), contentAlignment = Alignment.Center) {
                    Text(person.unread.toString(), color = Navy, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun AvatarFor(name: String, size: Int = 48, photoUrl: String = "") {
    val asset = when (name) {
        "أحمد محمد" -> "AVATAR_AHMED"
        "سارة" -> "AVATAR_LINA"
        "خالد" -> "AVATAR_SAIF"
        "مجموعة الأصدقاء" -> "GROUP_ICON"
        else -> ""
    }
    Box(Modifier.size(size.dp).background(Gold, CircleShape).padding(2.dp), contentAlignment = Alignment.Center) {
        when {
            photoUrl.isNotBlank() -> WisalMediaImage(photoUrl, "صورة $name", Modifier.fillMaxSize().clip(CircleShape), ContentScale.Crop)
            asset.isNotBlank() -> WisalPosterImage(asset, Modifier.fillMaxSize().clip(CircleShape), ContentScale.Crop)
            else -> Box(Modifier.fillMaxSize().background(Color(0xFF263D46), CircleShape), contentAlignment = Alignment.Center) {
                Text(name.trim().take(1).ifBlank { "و" }, color = Color.White, fontSize = (size * 0.42f).sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun Avatar(text: String, size: Int = 48) {
    Box(Modifier.size(size.dp).background(Gold, CircleShape).padding(2.dp), contentAlignment = Alignment.Center) {
        WisalPosterImage(if (text == "مج") "GROUP_ICON" else "AVATAR_PROFILE", Modifier.fillMaxSize().clip(CircleShape), ContentScale.Crop)
    }
}

@Composable
fun ChatScreen(person: Person, onBack: () -> Unit) {
    val context = LocalContext.current
    val gifImageLoader = remember(context) {
        ImageLoader.Builder(context).components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }.build()
    }
    var message by remember { mutableStateOf("") }
    var sent by remember { mutableStateOf(listOf<String>()) }
    var cloudMessages by remember(person.uid) { mutableStateOf(emptyList<WisalMessage>()) }
    var firstMessageSnapshot by remember(person.uid) { mutableStateOf(true) }
    var knownMessageIds by remember(person.uid) { mutableStateOf(emptySet<String>()) }
    var sendError by remember { mutableStateOf("") }
    var messageToEdit by remember(person.uid) { mutableStateOf<WisalMessage?>(null) }
    var editDraft by remember(person.uid) { mutableStateOf("") }
    var messageToDelete by remember(person.uid) { mutableStateOf<WisalMessage?>(null) }
    var messageActionBusy by remember { mutableStateOf(false) }
    var otherTyping by remember { mutableStateOf(false) }
    var otherOnline by remember(person.uid) { mutableStateOf(false) }
    var otherLastSeenText by remember(person.uid) { mutableStateOf("") }
    var otherBlocked by remember(person.uid) { mutableStateOf(false) }
    DisposableEffect(person.uid) {
        val uid = person.uid
        if (uid.isNullOrBlank()) {
            onDispose { }
        } else {
            val registration = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("publicProfiles").document(uid)
                .addSnapshotListener { snapshot, error ->
                    if (error == null && snapshot != null && snapshot.exists()) {
                        otherOnline = snapshot.getBoolean("isOnline") == true
                        val lastSeen = snapshot.getTimestamp("lastSeenAt")
                        otherLastSeenText = if (lastSeen == null) "" else
                            java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(lastSeen.toDate())
                    }
                }
            onDispose { registration.remove() }
        }
    }
    var localTyping by remember { mutableStateOf(false) }
    var uploadingImage by remember { mutableStateOf(false) }
    var showAttachmentOptions by remember { mutableStateOf(false) }
    var showWallpaperPicker by remember { mutableStateOf(false) }
    var voiceRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var voiceFile by remember { mutableStateOf<File?>(null) }
    var isRecordingVoice by remember { mutableStateOf(false) }
    val startVoiceRecording: () -> Unit = {
        if (person.uid == null) {
            sendError = "افتح محادثة حقيقية لتسجيل رسالة صوتية."
        } else {
            try {
                val file = File(context.cacheDir, "wisal-voice-${System.currentTimeMillis()}.m4a")
                val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
                recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                recorder.setAudioSamplingRate(44100)
                recorder.setAudioEncodingBitRate(96000)
                recorder.setOutputFile(file.absolutePath)
                recorder.prepare()
                recorder.start()
                voiceFile = file
                voiceRecorder = recorder
                isRecordingVoice = true
                sendError = "جارٍ تسجيل الرسالة الصوتية… اضغط زر الإيقاف لإرسالها."
            } catch (error: Exception) {
                voiceRecorder?.release()
                voiceRecorder = null
                isRecordingVoice = false
                sendError = error.localizedMessage ?: "تعذر بدء التسجيل. تحقق من إذن الميكروفون."
            }
        }
    }
    val stopVoiceRecording: () -> Unit = {
        val recorder = voiceRecorder
        val file = voiceFile
        if (recorder != null) {
            val stopped = runCatching { recorder.stop() }.isSuccess
            runCatching { recorder.release() }
            voiceRecorder = null
            voiceFile = null
            isRecordingVoice = false
            if (stopped && file != null && file.exists() && file.length() > 0L && person.uid != null) {
                uploadingImage = true
                sendError = "جارٍ إرسال الرسالة الصوتية…"
                WisalMessaging.sendAttachment(
                    person.uid!!, Uri.fromFile(file), "audio/mp4",
                    "voice-${System.currentTimeMillis()}.m4a",
                    onError = { sendError = it },
                    onComplete = { uploadingImage = false; file.delete(); if (sendError.startsWith("جارٍ")) sendError = "" }
                )
            } else {
                file?.delete()
                sendError = "لم يكتمل التسجيل. حاول مرة أخرى."
            }
        }
    }
    val voicePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceRecording() else sendError = "يحتاج وصال إلى إذن الميكروفون لتسجيل الرسائل الصوتية."
    }
    DisposableEffect(Unit) {
        onDispose {
            voiceRecorder?.let { recorder -> runCatching { recorder.stop() }; runCatching { recorder.release() } }
            voiceFile?.delete()
        }
    }
    var wallpaperIndex by remember(person.uid) {
        mutableStateOf(context.getSharedPreferences("wisal_chat_wallpapers", 0).getInt(person.uid ?: "preview", 8).coerceIn(ChatWallpapers.indices))
    }
    val emojiPickerVisible = remember { mutableStateOf(false) }
    var showPersonProfile by remember { mutableStateOf(false) }
    val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var incomingCall by remember(person.uid) { mutableStateOf<WisalCall?>(null) }
    var callError by remember { mutableStateOf("") }
    var requestedCallType by remember { mutableStateOf("audio") }
    val launchJitsiCall: (WisalCall) -> Unit = { call ->
        try {
            val options = JitsiMeetConferenceOptions.Builder()
                .setServerURL(URL("https://meet.jit.si"))
                .setRoom(call.room)
                .setAudioOnly(call.type == "audio")
                .setAudioMuted(false)
                .setVideoMuted(call.type == "audio")
                .setFeatureFlag("welcomepage.enabled", false)
                .setConfigOverride("requireDisplayName", true)
                .build()
            WisalCalls.markActiveCall(call.id)
            JitsiMeetActivity.launch(context, options)
        } catch (error: Exception) {
            WisalCalls.updateStatus(call.id, "missed")
            callError = error.localizedMessage ?: "تعذر فتح شاشة المكالمة."
        }
    }
    val callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val required = if (requestedCallType == "audio") listOf(Manifest.permission.RECORD_AUDIO)
            else listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        if (required.all { grants[it] == true }) {
            val target = person.uid
            if (target != null) {
                WisalCalls.create(target, requestedCallType) { call, problem ->
                    if (call != null) launchJitsiCall(call)
                    else callError = problem ?: "تعذر بدء المكالمة."
                }
            } else callError = "لا يمكن الاتصال بحساب المعاينة."
        } else callError = "يلزم السماح للميكروفون والكاميرا لإجراء المكالمة."
    }
    val cameraPicker = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        if (bitmap != null && person.uid != null) {
            val photoFile = File(context.cacheDir, "wisal-camera-${System.currentTimeMillis()}.jpg")
            runCatching { photoFile.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) } }
                .onSuccess {
                    uploadingImage = true
                    WisalMessaging.sendAttachment(person.uid!!, Uri.fromFile(photoFile), "image/jpeg", photoFile.name,
                        onError = { sendError = it }, onComplete = { uploadingImage = false; photoFile.delete() })
                }.onFailure { sendError = it.localizedMessage ?: "تعذر تجهيز الصورة الملتقطة." }
        }
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && person.uid != null) {
            uploadingImage = true
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "مرفق"
            WisalMessaging.sendAttachment(person.uid, uri, mime, fileName,
                onError = { sendError = it },
                onComplete = { uploadingImage = false }
            )
        }
    }

    DisposableEffect(person.uid) {
        val otherUid = person.uid
        if (otherUid == null) {
            onDispose { }
        } else {
            val stop = WisalMessaging.observeBlockStatus(
                otherUid,
                onChange = { otherBlocked = it },
                onError = { sendError = it }
            )
            onDispose { stop() }
        }
    }

    DisposableEffect(person.uid) {
        val otherUid = person.uid
        var stopMessages: (() -> Unit)? = null
        var stopTyping: (() -> Unit)? = null
        if (otherUid != null) {
            WisalMessaging.ensureChat(otherUid, onReady = {
                stopTyping = WisalMessaging.observeTyping(otherUid) { otherTyping = it }
                stopMessages = WisalMessaging.observeMessages(
                    otherUid,
                    onChange = { cloudMessages = it },
                    onError = { sendError = it }
                )
                if (context.getSharedPreferences("wisal_settings", 0).getBoolean("read_receipts", true)) WisalMessaging.markRead(otherUid)
            }, onError = { sendError = it })
            onDispose {
                stopMessages?.invoke()
                stopTyping?.invoke()
                WisalMessaging.setTyping(otherUid, false)
            }
        } else onDispose { }
    }

    LaunchedEffect(cloudMessages, person.uid) {
        if (person.uid != null) {
            val currentIds = cloudMessages.map { it.id }.toSet()
            if (firstMessageSnapshot) {
                knownMessageIds = currentIds
                firstMessageSnapshot = false
            } else {
                val addedIncoming = cloudMessages.any { it.id !in knownMessageIds && it.senderId != myUid }
                if (addedIncoming && context.getSharedPreferences("wisal_settings", 0).getBoolean("message_sounds", true)) WisalMessaging.playMessageTone()
                knownMessageIds = currentIds
            }
            if (context.getSharedPreferences("wisal_settings", 0).getBoolean("read_receipts", true)) WisalMessaging.markRead(person.uid!!)
        }
    }

    LaunchedEffect(message, person.uid) {
        val otherUid = person.uid ?: return@LaunchedEffect
        if (message.isNotBlank()) {
            if (!localTyping) {
                localTyping = true
                WisalMessaging.setTyping(otherUid, true)
            }
            delay(1800)
            WisalMessaging.setTyping(otherUid, false)
            localTyping = false
        } else if (localTyping) {
            WisalMessaging.setTyping(otherUid, false)
            localTyping = false
        }
    }

    val darkChat = MaterialTheme.colorScheme.background == Color(0xFF101A16)
    Box(Modifier.fillMaxSize().background(if (darkChat) Color(0xFF101A16) else ChatWallpapers[wallpaperIndex])) {
        if (!darkChat) when (wallpaperIndex) {
            8 -> Image(
                painter = painterResource(R.drawable.wisal_landscape_4k_q85),
                contentDescription = "خلفية طيور ورسائل",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            in 6..7 -> WisalSpaceWallpaper(Modifier.fillMaxSize(), wallpaperIndex)
            else -> WisalChatDoodleWallpaper(Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxSize().background(Color.Transparent).statusBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().height(58.dp).background(MaterialTheme.colorScheme.surface).padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(modifier = Modifier.size(34.dp), onClick = onBack) { Icon(Icons.Default.ArrowForward, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp)) }
            AvatarFor(person.name, 30, person.photoUrl)
            Spacer(Modifier.width(7.dp))
            Column(Modifier.weight(1f)) {
                Text(person.name, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                Text(
                    when {
                        person.uid == null -> "معاينة"
                        otherTyping -> "يكتب الآن..."
                        otherOnline -> "متصل الآن"
                        otherLastSeenText.isNotBlank() -> "آخر ظهور $otherLastSeenText"
                        else -> "محادثة وصال"
                    },
                    color = if (otherTyping || otherOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp, maxLines = 1
                )
            }
            IconButton(modifier = Modifier.size(34.dp), onClick = { showPersonProfile = true }) { Icon(Icons.Default.Info, "الملف الشخصي", tint = Gold, modifier = Modifier.size(18.dp)) }
            IconButton(modifier = Modifier.size(34.dp), onClick = { requestedCallType = "audio"; callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }, enabled = person.uid != null && !otherBlocked) { Icon(Icons.Default.Call, "مكالمة صوتية", tint = Color.White, modifier = Modifier.size(19.dp)) }
            IconButton(modifier = Modifier.size(34.dp), onClick = { showWallpaperPicker = true }) { Icon(Icons.Default.Wallpaper, "خلفية المحادثة", tint = Gold, modifier = Modifier.size(18.dp)) }
            IconButton(modifier = Modifier.size(34.dp), onClick = { requestedCallType = "video"; callPermissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)) }, enabled = person.uid != null && !otherBlocked) { Icon(Icons.Default.Videocam, "مكالمة فيديو", tint = Color.White, modifier = Modifier.size(19.dp)) }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            reverseLayout = false
        ) {
            if (person.uid == null) {
                item { Bubble("هذه محادثة تجريبية قديمة. ابحث عن حساب وصال برقم هاتفه لبدء محادثة حقيقية.", false) }
                items(sent) { Bubble(it, true) }
            } else {
                items(cloudMessages, key = { it.id }) { item ->
                    val mine = item.senderId == myUid
                    var itemActionsExpanded by remember(item.id) { mutableStateOf(false) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End) {
                        Surface(
                            color = if (mine) (if (darkChat) Color(0xFF174B32) else Color(0xFFD9FDD3)) else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp
                        ) {
                            Column(Modifier.padding(horizontal = 13.dp, vertical = 8.dp)) {
                                if (mine && person.uid != null) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        Box {
                                            IconButton(onClick = { itemActionsExpanded = true }, modifier = Modifier.size(22.dp)) {
                                                Icon(Icons.Default.MoreVert, contentDescription = "إجراءات الرسالة", tint = Muted, modifier = Modifier.size(17.dp))
                                            }
                                            DropdownMenu(expanded = itemActionsExpanded, onDismissRequest = { itemActionsExpanded = false }) {
                                                if (item.type == "text" && item.mediaUrl.isBlank() && item.createdAt > 0L && System.currentTimeMillis() - item.createdAt <= 900_000L) {
                                                    DropdownMenuItem(
                                                        text = { Text("تعديل") },
                                                        onClick = { itemActionsExpanded = false; editDraft = item.text; messageToEdit = item }
                                                    )
                                                }
                                                DropdownMenuItem(
                                                    text = { Text("حذف", color = Color(0xFFB3261E)) },
                                                    onClick = { itemActionsExpanded = false; messageToDelete = item }
                                                )
                                            }
                                        }
                                    }
                                }
                                if (item.type == "audio" && item.mediaUrl.isNotBlank()) {
                                    WisalAudioMessage(item.mediaUrl, mine)
                                } else if (item.type == "image" && item.mediaUrl.isNotBlank()) {
                                    WisalMediaImage(
                                        mediaUrl = item.mediaUrl,
                                        contentDescription = "صورة مرسلة",
                                        modifier = Modifier.widthIn(max = 280.dp).heightIn(max = 360.dp).clip(RoundedCornerShape(12.dp)),
                                        contentScale = ContentScale.Fit,
                                        imageLoader = gifImageLoader
                                    )
                                } else if (item.mediaUrl.isNotBlank()) {
                                    TextButton(onClick = {
                                        downloadWisalMedia(context, item.mediaUrl, item.fileName.ifBlank { "wisal-file" }) { sendError = it }
                                    }) {
                                        Icon(Icons.Default.AttachFile, null, tint = Gold)
                                        Text(item.fileName.ifBlank { item.text }, color = Ink)
                                    }
                                } else {
                                    Text(item.text, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                                }
                                Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(android.text.format.DateFormat.format("HH:mm", item.createdAt).toString(), color = Color(0xFF7A858C), fontSize = 9.sp)
                                    if (mine) {
                                        val delivered = item.deliveredTo.contains(person.uid)
                                        val read = item.readBy.contains(person.uid)
                                        Text(when { read -> "✓✓"; delivered -> "✓✓"; else -> "✓" }, color = if (read) Color(0xFF168BC4) else Color(0xFF7A858C), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                }
            }
        }
        if (otherBlocked) {
            Text(
                "لقد حظرت هذا المستخدم. أزل الحظر من إعدادات الخصوصية لتتمكن من إرسال الرسائل أو الاتصال.",
                color = Color(0xFFB3261E),
                fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
        if (callError.isNotBlank()) {
            Text(callError, color = Color(0xFFD32F2F), fontSize = 11.sp, modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 5.dp))
        }
        if (sendError.isNotBlank()) {
            Text(sendError, color = Color(0xFFFFB4AB), modifier = Modifier.padding(horizontal = 12.dp), fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(36.dp), onClick = { emojiPickerVisible.value = !emojiPickerVisible.value }) { Icon(Icons.Default.EmojiEmotions, null, tint = Gold) }
            IconButton(modifier = Modifier.size(36.dp), onClick = {
                if (person.uid == null) sendError = "ابدأ محادثة حقيقية أولاً."
                else showAttachmentOptions = true
            }, enabled = !uploadingImage && !otherBlocked) {
                if (uploadingImage) CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Gold)
                else Icon(Icons.Default.AttachFile, null, tint = Gold)
            }
            OutlinedTextField(
                value = message, onValueChange = { message = it; sendError = "" },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp), enabled = !otherBlocked, placeholder = { Text("اكتب رسالة...", color = Muted, fontSize = 13.sp) },
                shape = RoundedCornerShape(24.dp), singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = MaterialTheme.colorScheme.onSurface, unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary, unfocusedBorderColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.background, unfocusedContainerColor = MaterialTheme.colorScheme.background, cursorColor = MaterialTheme.colorScheme.primary
                )
            )
            if (message.isBlank()) {
                IconButton(modifier = Modifier.size(42.dp), enabled = !uploadingImage && !otherBlocked, onClick = {
                    if (isRecordingVoice) stopVoiceRecording()
                    else if (person.uid == null) sendError = "افتح محادثة حقيقية لتسجيل رسالة صوتية."
                    else voicePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }) {
                    Icon(
                        if (isRecordingVoice) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isRecordingVoice) "إيقاف وإرسال التسجيل" else "تسجيل رسالة صوتية",
                        tint = if (isRecordingVoice) Color(0xFFD32F2F) else Gold,
                        modifier = Modifier.size(27.dp)
                    )
                }
            } else {
                IconButton(modifier = Modifier.size(42.dp), enabled = !uploadingImage && !otherBlocked, onClick = {
                    val outgoing = message.trim()
                    if (person.uid != null) {
                        WisalMessaging.sendText(person.uid, outgoing, onError = { sendError = it }, onSent = { if (context.getSharedPreferences("wisal_settings", 0).getBoolean("message_sounds", true)) WisalMessaging.playMessageTone() })
                    } else sent = sent + outgoing
                    message = ""
                }) {
                    Icon(Icons.Default.Send, contentDescription = "إرسال", tint = Gold, modifier = Modifier.size(25.dp))
                }
            }
        }
        if (showWallpaperPicker) {
            AlertDialog(
                onDismissRequest = { showWallpaperPicker = false },
                title = { Text("اختر خلفية المحادثة", color = Ink) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChatWallpapers.chunked(3).forEachIndexed { rowIndex, colors ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                colors.forEachIndexed { columnIndex, color ->
                                    val index = rowIndex * 3 + columnIndex
                                    Surface(
                                        modifier = Modifier.weight(1f).height(58.dp).clickable {
                                            wallpaperIndex = index
                                            context.getSharedPreferences("wisal_chat_wallpapers", 0).edit().putInt(person.uid ?: "preview", index).apply()
                                            showWallpaperPicker = false
                                        }, color = color, shape = RoundedCornerShape(12.dp),
                                        border = if (wallpaperIndex == index) androidx.compose.foundation.BorderStroke(2.dp, Gold) else null
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            when (index) {
                                                8 -> Image(painter = painterResource(R.drawable.wisal_landscape_4k_q85), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                                in 6..7 -> WisalSpaceWallpaper(Modifier.fillMaxSize(), index)
                                                else -> {
                                                    Box(Modifier.fillMaxSize().background(color))
                                                    WisalChatDoodleWallpaper(Modifier.fillMaxSize())
                                                }
                                            }
                                            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Bottom) {
                                                Text(WallpaperNames[index], color = if (index >= 6) Color.White else Ink, fontSize = 9.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().background(if (index >= 6) Color(0x99000000) else Color(0x99FFFFFF)).padding(3.dp))
                                            }
                                            if (wallpaperIndex == index) Icon(Icons.Default.Check, null, tint = if (index >= 6) Color.White else Navy)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showWallpaperPicker = false }) { Text("إغلاق", color = Gold) } },
                containerColor = Panel
            )
        }
        if (showAttachmentOptions) {
            AlertDialog(
                onDismissRequest = { showAttachmentOptions = false },
                title = { Text("إرفاق محتوى", color = Ink) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("اختر ما تريد إرساله في محادثتك", color = Muted, fontSize = 12.sp)
                        listOf(Triple("الكاميرا", "camera", Icons.Default.CameraAlt), Triple("الصور", "image/*", Icons.Default.PhotoLibrary), Triple("GIF متحرك", "image/gif", Icons.Default.Image), Triple("الفيديو", "video/*", Icons.Default.VideoLibrary), Triple("ملف صوتي", "audio/*", Icons.Default.Headphones), Triple("مستند أو ملف", "*/*", Icons.Default.Description)).chunked(2).forEach { rowItems ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                rowItems.forEach { (label, mime, icon) ->
                                    Surface(modifier = Modifier.weight(1f).height(86.dp).clickable { showAttachmentOptions = false; if (mime == "camera") cameraPicker.launch(null) else attachmentPicker.launch(mime) }, color = Color(0xFFF3F8F5), shape = RoundedCornerShape(14.dp)) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                            Icon(icon, contentDescription = label, tint = Navy2, modifier = Modifier.size(27.dp))
                                            Spacer(Modifier.height(6.dp)); Text(label, color = Ink, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showAttachmentOptions = false }) { Text("إغلاق", color = Gold) } },
                containerColor = Panel
            )
        }
        if (emojiPickerVisible.value) {
            WisalEmojiPicker(onEmoji = { message += it })
        }
        }
        if (messageToEdit != null) {
            val selectedMessage = messageToEdit!!
            AlertDialog(
                onDismissRequest = { if (!messageActionBusy) messageToEdit = null },
                title = { Text("تعديل الرسالة", color = Ink) },
                text = {
                    OutlinedTextField(
                        value = editDraft,
                        onValueChange = { editDraft = it.take(10_000) },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2,
                        maxLines = 6
                    )
                },
                confirmButton = {
                    TextButton(enabled = !messageActionBusy && editDraft.trim().isNotBlank() && editDraft.trim() != selectedMessage.text,
                        onClick = {
                            messageActionBusy = true
                            WisalMessaging.editDirectMessage(person.uid!!, selectedMessage.id, editDraft) { ok, problem ->
                                messageActionBusy = false
                                if (ok) {
                                    messageToEdit = null
                                    sendError = "تم تعديل الرسالة."
                                } else sendError = problem ?: "تعذر تعديل الرسالة."
                            }
                        }) { Text(if (messageActionBusy) "جارٍ الحفظ…" else "حفظ") }
                },
                dismissButton = {
                    TextButton(enabled = !messageActionBusy, onClick = { messageToEdit = null }) { Text("إلغاء") }
                }
            )
        }
        if (messageToDelete != null) {
            val selectedMessage = messageToDelete!!
            AlertDialog(
                onDismissRequest = { if (!messageActionBusy) messageToDelete = null },
                title = { Text("حذف الرسالة", color = Ink) },
                text = { Text("هل تريد حذف هذه الرسالة من المحادثة؟", color = Muted) },
                confirmButton = {
                    TextButton(enabled = !messageActionBusy, onClick = {
                        messageActionBusy = true
                        WisalMessaging.deleteDirectMessage(person.uid!!, selectedMessage.id) { ok, problem ->
                            messageActionBusy = false
                            messageToDelete = null
                            sendError = if (ok) "تم حذف الرسالة." else (problem ?: "تعذر حذف الرسالة.")
                        }
                    }) { Text(if (messageActionBusy) "جارٍ الحذف…" else "حذف", color = Color(0xFFB3261E)) }
                },
                dismissButton = {
                    TextButton(enabled = !messageActionBusy, onClick = { messageToDelete = null }) { Text("إلغاء") }
                }
            )
        }
        if (showPersonProfile) {
            PersonProfileDialog(
                person = person,
                canBlock = person.uid != null && !otherBlocked,
                onDismiss = { showPersonProfile = false },
                onBlock = {
                    val targetUid = person.uid
                    if (targetUid != null) {
                        WisalMessaging.blockUser(targetUid, person.name, person.photoUrl) { ok, problem ->
                            if (ok) {
                                otherBlocked = true
                                showPersonProfile = false
                                sendError = "تم حظر المستخدم. يمكنك إدارة الحظر من إعدادات الخصوصية."
                            } else {
                                sendError = problem ?: "تعذر حظر المستخدم."
                            }
                        }
                    }
                }
            )
        }
    }
}


@Composable
fun PersonProfileDialog(
    person: Person,
    onDismiss: () -> Unit,
    canBlock: Boolean = false,
    onBlock: () -> Unit = {}
) {
    var confirmBlock by remember(person.uid) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("الملف الشخصي", color = Ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
                AvatarFor(person.name, 82, person.photoUrl)
                Text(person.name, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (person.phoneNumber.isNotBlank()) Text(person.phoneNumber, color = Navy2, fontSize = 14.sp)
                else Text("رقم الهاتف غير متاح للعرض في هذا الملف حفاظاً على الخصوصية.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                if (canBlock) {
                    TextButton(onClick = { confirmBlock = true }) {
                        Text("حظر هذا المستخدم", color = Color(0xFFB3261E))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق", color = Navy2) } },
        containerColor = Color.White
    )
    if (confirmBlock) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text("حظر المستخدم", color = Ink) },
            text = { Text("لن تتمكن أنت وهذا المستخدم من بدء محادثة خاصة أو إرسال رسائل لبعضكما. يمكنك إلغاء الحظر لاحقاً من إعدادات الخصوصية.", color = Muted) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBlock = false
                    onBlock()
                }) { Text("حظر", color = Color(0xFFB3261E)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBlock = false }) { Text("إلغاء", color = Muted) }
            }
        )
    }
}

@Composable
fun WisalSpaceWallpaper(modifier: Modifier = Modifier, variant: Int = 6) {
    Canvas(modifier) {
        drawRect(if (variant == 6) Color(0xFF071522) else Color(0xFF11152A))
        val stars = listOf(
            androidx.compose.ui.geometry.Offset(.08f * size.width, .10f * size.height),
            androidx.compose.ui.geometry.Offset(.23f * size.width, .22f * size.height),
            androidx.compose.ui.geometry.Offset(.82f * size.width, .12f * size.height),
            androidx.compose.ui.geometry.Offset(.72f * size.width, .34f * size.height),
            androidx.compose.ui.geometry.Offset(.13f * size.width, .55f * size.height),
            androidx.compose.ui.geometry.Offset(.88f * size.width, .67f * size.height),
            androidx.compose.ui.geometry.Offset(.42f * size.width, .82f * size.height),
            androidx.compose.ui.geometry.Offset(.76f * size.width, .91f * size.height)
        )
        stars.forEachIndexed { i, p -> drawCircle(if (i % 2 == 0) Color(0xFFFFE7A3) else Color(0xFFB9D8FF), if (i % 3 == 0) 3.2f else 2f, p) }
        val planetColors = listOf(Color(0xFF264E69), Color(0xFF624A7D), Color(0xFF276B68))
        val centers = listOf(
            androidx.compose.ui.geometry.Offset(size.width * .18f, size.height * .30f),
            androidx.compose.ui.geometry.Offset(size.width * .82f, size.height * .53f),
            androidx.compose.ui.geometry.Offset(size.width * .30f, size.height * .78f)
        )
        centers.forEachIndexed { i, c ->
            drawCircle(planetColors[i], 25f + i * 4f, c)
            drawCircle(Color(0xFFB7C6D4).copy(alpha = .65f), 25f + i * 4f, c, style = Stroke(1.5f))
            drawOval(Color(0xFFB7C6D4).copy(alpha = .38f), topLeft = androidx.compose.ui.geometry.Offset(c.x - 39f, c.y - 10f), size = androidx.compose.ui.geometry.Size(78f, 20f), style = Stroke(2f))
        }
        val bubbleColors = listOf(Color(0xFF1C806D), Color(0xFF34536B), Color(0xFF9A5C83), Color(0xFF2478A6))
        for (i in 0..5) {
            val x = (i % 2) * size.width * .49f + size.width * .06f
            val y = size.height * (.18f + i * .115f)
            drawRoundRect(bubbleColors[i % bubbleColors.size].copy(alpha = .20f), topLeft = androidx.compose.ui.geometry.Offset(x, y), size = androidx.compose.ui.geometry.Size(size.width * .31f, 24f + (i % 2) * 5f), cornerRadius = CornerRadius(12f), style = Stroke(1.7f))
            drawCircle(Color.White.copy(alpha = .55f), 2f, androidx.compose.ui.geometry.Offset(x + 12f, y + 12f))
            drawLine(Color.White.copy(alpha = .35f), androidx.compose.ui.geometry.Offset(x + 20f, y + 10f), androidx.compose.ui.geometry.Offset(x + size.width * .22f, y + 10f), 1.5f)
        }
        for (i in 0..8) {
            val x = size.width * ((i * 37 % 91) / 100f)
            val y = size.height * ((i * 23 % 95) / 100f)
            drawLine(Color(0xFFB9D8FF).copy(alpha = .28f), androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Offset(x + 8f, y - 5f), 1f)
        }
    }
}

@Composable
fun WisalEmojiPicker(onEmoji: (String) -> Unit) {
    val emojis = listOf("😀","😂","🥹","😭","❤️","👍","🙏","😍","😊","😎","🥰","😘","😅","🤣","😉","🤔","😴","😢","😡","👏","🎉","🔥","💯","🤝","🌹","✨","🙌","💚","🥳","😇","🤗","💪")
    Surface(color = Color(0xFF202C33), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 7.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            emojis.chunked(8).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    row.forEach { emoji ->
                        Text(emoji, modifier = Modifier.clickable { onEmoji(emoji) }.padding(horizontal = 3.dp, vertical = 2.dp), fontSize = 22.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun WisalChatDoodleWallpaper(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stepX = size.width / 4.2f
        val stepY = 104f
        // Soft olive-grey ink keeps the wallpaper light and readable, like a chat app background.
        val ink = Color(0xFF71877B).copy(alpha = 0.19f)
        val faint = Color(0xFF8B9A90).copy(alpha = 0.14f)
        var row = 0
        var y = 22f
        while (y < size.height + 90f) {
            var col = 0
            var x = if (row % 2 == 0) 14f else stepX / 2f
            while (x < size.width + 70f) {
                when ((row * 3 + col) % 6) {
                    0 -> {
                        // Rounded message bubble with two tiny text strokes.
                        drawRoundRect(ink, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(38f, 25f), CornerRadius(8f), style = Stroke(2f))
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 10f, y + 25f), androidx.compose.ui.geometry.Offset(x + 5f, y + 31f), 2f)
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 5f, y + 31f), androidx.compose.ui.geometry.Offset(x + 16f, y + 25f), 2f)
                        drawLine(faint, androidx.compose.ui.geometry.Offset(x + 8f, y + 9f), androidx.compose.ui.geometry.Offset(x + 29f, y + 9f), 1.7f)
                        drawLine(faint, androidx.compose.ui.geometry.Offset(x + 8f, y + 16f), androidx.compose.ui.geometry.Offset(x + 24f, y + 16f), 1.7f)
                    }
                    1 -> {
                        // A small bird in flight, with a different wing shape from the old pattern.
                        val bird = androidx.compose.ui.graphics.Path().apply {
                            moveTo(x, y + 19f)
                            cubicTo(x + 8f, y + 5f, x + 14f, y + 7f, x + 19f, y + 17f)
                            cubicTo(x + 25f, y + 3f, x + 34f, y + 5f, x + 41f, y + 16f)
                            cubicTo(x + 31f, y + 12f, x + 26f, y + 22f, x + 19f, y + 25f)
                            cubicTo(x + 12f, y + 22f, x + 7f, y + 16f, x, y + 19f)
                        }
                        drawPath(bird, ink, style = Stroke(2.1f))
                        drawCircle(faint, 1.8f, androidx.compose.ui.geometry.Offset(x + 35f, y + 15f))
                    }
                    2 -> {
                        // Tiny outgoing message with a double tick.
                        drawRoundRect(faint, androidx.compose.ui.geometry.Offset(x + 3f, y + 3f), androidx.compose.ui.geometry.Size(33f, 22f), CornerRadius(7f), style = Stroke(2f))
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 20f, y + 16f), androidx.compose.ui.geometry.Offset(x + 24f, y + 20f), 1.8f)
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 24f, y + 20f), androidx.compose.ui.geometry.Offset(x + 31f, y + 11f), 1.8f)
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 25f, y + 16f), androidx.compose.ui.geometry.Offset(x + 28f, y + 19f), 1.5f)
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 28f, y + 19f), androidx.compose.ui.geometry.Offset(x + 34f, y + 11f), 1.5f)
                    }
                    3 -> {
                        // A little speech bubble pair.
                        drawRoundRect(ink, androidx.compose.ui.geometry.Offset(x + 2f, y + 5f), androidx.compose.ui.geometry.Size(25f, 18f), CornerRadius(7f), style = Stroke(1.8f))
                        drawRoundRect(faint, androidx.compose.ui.geometry.Offset(x + 15f, y + 17f), androidx.compose.ui.geometry.Size(25f, 18f), CornerRadius(7f), style = Stroke(1.8f))
                    }
                    4 -> {
                        // Stylized feather / bird wing.
                        val feather = androidx.compose.ui.graphics.Path().apply {
                            moveTo(x + 3f, y + 27f)
                            cubicTo(x + 9f, y + 4f, x + 29f, y + 1f, x + 38f, y + 8f)
                            cubicTo(x + 29f, y + 26f, x + 16f, y + 30f, x + 3f, y + 27f)
                        }
                        drawPath(feather, faint, style = Stroke(2f))
                        drawLine(ink, androidx.compose.ui.geometry.Offset(x + 5f, y + 26f), androidx.compose.ui.geometry.Offset(x + 31f, y + 8f), 1.5f)
                    }
                    else -> {
                        // Three small dots and a tiny heart-like accent.
                        drawCircle(ink, 2.2f, androidx.compose.ui.geometry.Offset(x + 7f, y + 15f))
                        drawCircle(ink, 2.2f, androidx.compose.ui.geometry.Offset(x + 17f, y + 15f))
                        drawCircle(ink, 2.2f, androidx.compose.ui.geometry.Offset(x + 27f, y + 15f))
                        drawCircle(faint, 3.5f, androidx.compose.ui.geometry.Offset(x + 38f, y + 6f), style = Stroke(1.5f))
                    }
                }
                x += stepX
                col++
            }
            y += stepY
            row++
        }
    }
}

private fun isTrustedWisalMediaUrl(value: String): Boolean {
    return runCatching {
        val uri = Uri.parse(value)
        uri.scheme.equals("https", ignoreCase = true)
            && uri.host.equals("wisal-android.dalmslma.workers.dev", ignoreCase = true)
            && uri.port == -1
            && uri.userInfo == null
            && uri.query.isNullOrEmpty()
            && uri.fragment.isNullOrEmpty()
            && uri.path.orEmpty().startsWith("/v1/media/chat-media/")
    }.getOrDefault(false)
}

@Composable
fun WisalMediaImage(
    mediaUrl: String,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    imageLoader: ImageLoader? = null
) {
    val context = LocalContext.current
    var request by remember(mediaUrl) { mutableStateOf<ImageRequest?>(null) }
    LaunchedEffect(mediaUrl) {
        request = null
        val uri = runCatching { Uri.parse(mediaUrl) }.getOrNull()
        if (!uri?.scheme.equals("https", ignoreCase = true)) return@LaunchedEffect

        val builder = ImageRequest.Builder(context)
            .data(mediaUrl)
            .crossfade(true)
        if (isTrustedWisalMediaUrl(mediaUrl)) {
            val token = runCatching {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()
            if (token.isNullOrBlank()) return@LaunchedEffect
            builder.setHeader("Authorization", "Bearer $token")
        }
        request = builder.build()
    }
    val imageRequest = request
    if (imageRequest != null) {
        if (imageLoader == null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale
            )
        } else {
            AsyncImage(
                model = imageRequest,
                imageLoader = imageLoader,
                contentDescription = contentDescription,
                modifier = modifier,
                contentScale = contentScale
            )
        }
    }
}

@Composable
fun WisalAudioMessage(mediaUrl: String, mine: Boolean) {
    val context = LocalContext.current
    var player by remember(mediaUrl) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(mediaUrl) { mutableStateOf(false) }
    var loading by remember(mediaUrl) { mutableStateOf(false) }
    val trustedMediaUrl = remember(mediaUrl) { isTrustedWisalMediaUrl(mediaUrl) }
    val secureHttpsUrl = remember(mediaUrl) {
        runCatching { Uri.parse(mediaUrl).scheme.equals("https", ignoreCase = true) }.getOrDefault(false)
    }
    var mediaAuthToken by remember(mediaUrl) { mutableStateOf<String?>(null) }
    LaunchedEffect(mediaUrl, trustedMediaUrl) {
        mediaAuthToken = if (trustedMediaUrl) {
            runCatching {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            }.getOrNull()
        } else null
    }
    DisposableEffect(mediaUrl) {
        onDispose { runCatching { player?.release() }; player = null }
    }
    Row(
        Modifier.widthIn(min = 190.dp, max = 260.dp)
            .background(if (mine) Color(0xFFD9FDD3) else Color.White, RoundedCornerShape(14.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(enabled = (secureHttpsUrl && (!trustedMediaUrl || !mediaAuthToken.isNullOrBlank())) || player != null, onClick = {
            val current = player
            if (current != null && playing) {
                runCatching { current.pause() }
                playing = false
            } else if (current != null && !loading) {
                runCatching { current.start() }
                playing = true
            } else if (current == null && !loading) {
                loading = true
                val created = MediaPlayer()
                player = created
                created.setOnPreparedListener { loading = false; playing = true; it.start() }
                created.setOnCompletionListener {
                    playing = false
                    loading = false
                    runCatching { it.release() }
                    player = null
                }
                created.setOnErrorListener { mp, _, _ ->
                    playing = false
                    loading = false
                    runCatching { mp.release() }
                    player = null
                    true
                }
                runCatching {
                    val headers = if (trustedMediaUrl) {
                        hashMapOf("Authorization" to "Bearer ${mediaAuthToken}")
                    } else {
                        emptyMap()
                    }
                    created.setDataSource(context, Uri.parse(mediaUrl), headers)
                    created.prepareAsync()
                }.onFailure {
                    loading = false
                    runCatching { created.release() }
                    player = null
                }
            }
        }) {
            if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Navy)
            else Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, contentDescription = "تشغيل الرسالة الصوتية", tint = Navy, modifier = Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f)) {
            Text("رسالة صوتية", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(if (playing) "قيد التشغيل" else "اضغط للاستماع", color = Muted, fontSize = 10.sp)
        }
        Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Navy)
    }
}

@Composable
fun Bubble(text: String, mine: Boolean) {
    val darkChat = MaterialTheme.colorScheme.background == Color(0xFF101A16)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.Start else Arrangement.End) {
        Surface(color = if (mine) (if (darkChat) Color(0xFF174B32) else Color(0xFFD9FDD3)) else MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), shadowElevation = 1.dp) {
            Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = Ink, fontSize = 14.sp)
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
fun StatusPage() {
    val context = LocalContext.current
    val currentUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var statuses by remember { mutableStateOf(emptyList<WisalStatus>()) }
    var statusError by remember { mutableStateOf("") }
    var statusFeedback by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var selectedStatus by remember { mutableStateOf<WisalStatus?>(null) }

    val publishStatus: (Uri?, String) -> Unit = { uri, fallbackMime ->
        if (uri != null) {
            uploading = true
            statusFeedback = "جارٍ رفع الحالة…"
            val mime = context.contentResolver.getType(uri) ?: fallbackMime
            val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                ?: "wisal-status-${System.currentTimeMillis()}"
            WisalMessaging.createStatus(uri, mime, fileName) { ok, problem ->
                uploading = false
                statusFeedback = if (ok) "تم نشر حالتك لمدة 24 ساعة." else (problem ?: "تعذر نشر الحالة.")
            }
        }
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        publishStatus(uri, "image/jpeg")
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        publishStatus(uri, "video/mp4")
    }

    DisposableEffect(Unit) {
        val stop = WisalMessaging.observeStatuses(
            onChange = { statuses = it },
            onError = { statusError = it }
        )
        onDispose { stop() }
    }

    fun openStatus(status: WisalStatus) {
        if (status.ownerUid != currentUid) {
            WisalMessaging.markStatusViewed(status.id) { ok, problem ->
                if (!ok) statusFeedback = problem ?: "تعذر تسجيل مشاهدة الحالة."
            }
        }
        selectedStatus = status
    }

    Column(Modifier.fillMaxSize().background(Color.White).padding(16.dp)) {
        Text("الحالات", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text("انشر صورة أو فيديو يظهر لمدة 24 ساعة.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { imagePicker.launch("image/*") },
                enabled = !uploading,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("إضافة صورة")
            }
            OutlinedButton(
                onClick = { videoPicker.launch("video/*") },
                enabled = !uploading,
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.VideoLibrary, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("إضافة فيديو")
            }
        }
        if (uploading) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp), color = Navy2)
        }
        if (statusFeedback.isNotBlank()) {
            Text(statusFeedback, color = if (statusFeedback.startsWith("تم")) Navy2 else Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
        }
        if (statusError.isNotBlank()) {
            Text(statusError, color = Color(0xFFB3261E), fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text("التحديثات الأخيرة", color = Navy2, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        if (statuses.isEmpty()) {
            Text("لا توجد حالات منشورة حالياً. أضف أول صورة أو فيديو.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 16.dp))
        } else {
            LazyColumn {
                items(statuses, key = { it.id }) { status ->
                    Row(
                        Modifier.fillMaxWidth().clickable { openStatus(status) }.padding(vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(58.dp).background(Color(0xFFE5F3EA), CircleShape).padding(3.dp), contentAlignment = Alignment.Center) {
                            if (status.type == "image") {
                                WisalMediaImage(
                                    mediaUrl = status.mediaUrl,
                                    contentDescription = "حالة صورة",
                                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Icon(Icons.Default.PlayCircleFilled, contentDescription = "حالة فيديو", tint = Navy2, modifier = Modifier.size(34.dp))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (status.ownerUid == currentUid) "حالتي" else status.ownerName.ifBlank { "مستخدم وصال" },
                                color = Ink, fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                (if (status.type == "video") "فيديو" else "صورة") + " · " +
                                    android.text.format.DateFormat.format("HH:mm", status.createdAt),
                                color = Muted, fontSize = 11.sp
                            )
                            if (status.ownerUid == currentUid) {
                                Text("المشاهدات: ${status.viewCount}", color = Navy2, fontSize = 11.sp)
                            }
                        }
                        Icon(Icons.Default.ChevronRight, contentDescription = "فتح الحالة", tint = Muted)
                    }
                    HorizontalDivider(color = Color(0xFFE9EEEB))
                }
            }
        }
    }
    selectedStatus?.let { status ->
        WisalStatusViewer(status = status, onDismiss = { selectedStatus = null })
    }
}

@Composable
fun WisalStatusViewer(status: WisalStatus, onDismiss: () -> Unit) {
    val trustedStatusMedia = remember(status.mediaUrl) { isTrustedWisalMediaUrl(status.mediaUrl) }
    var mediaHeaders by remember(status.mediaUrl) { mutableStateOf<MutableMap<String, String>?>(null) }
    LaunchedEffect(status.mediaUrl, trustedStatusMedia) {
        mediaHeaders = null
        val uri = runCatching { Uri.parse(status.mediaUrl) }.getOrNull()
        if (!uri?.scheme.equals("https", ignoreCase = true)) return@LaunchedEffect
        if (!trustedStatusMedia) {
            mediaHeaders = hashMapOf()
            return@LaunchedEffect
        }
        val token = runCatching {
            FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
        }.getOrNull()
        if (!token.isNullOrBlank()) mediaHeaders = hashMapOf("Authorization" to "Bearer $token")
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .heightIn(min = 360.dp, max = 640.dp)
                .background(Color.Black, RoundedCornerShape(18.dp))
                .padding(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (status.ownerName.isBlank()) "مستخدم وصال" else status.ownerName,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        android.text.format.DateFormat.format("dd/MM · HH:mm", status.createdAt).toString(),
                        color = Color.LightGray,
                        fontSize = 11.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "إغلاق الحالة", tint = Color.White)
                }
            }
            Box(
                Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (status.type == "video") {
                    if (mediaHeaders == null) {
                        CircularProgressIndicator(color = Color.White)
                    } else {
                        AndroidView(
                            factory = { viewContext ->
                                VideoView(viewContext).apply {
                                    setBackgroundColor(android.graphics.Color.BLACK)
                                    val controller = MediaController(viewContext)
                                    controller.setAnchorView(this)
                                    setMediaController(controller)
                                    setVideoURI(Uri.parse(status.mediaUrl), mediaHeaders!!)
                                    setOnPreparedListener { player ->
                                        player.isLooping = true
                                        start()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                            onRelease = { view -> runCatching { view.stopPlayback() } }
                        )
                    }
                } else {
                    WisalMediaImage(
                        mediaUrl = status.mediaUrl,
                        contentDescription = "حالة",
                        modifier = Modifier.fillMaxWidth().fillMaxHeight(),
                        contentScale = ContentScale.Fit
                    )
                }
            }
            if (status.ownerUid == FirebaseAuth.getInstance().currentUser?.uid) {
                Text("المشاهدات: " + status.viewCount, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
fun GroupsPage(onOpen: (WisalGroup) -> Unit) {
    var groups by remember { mutableStateOf(emptyList<WisalGroup>()) }
    var error by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var groupName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val stop = WisalMessaging.observeMyGroups({ groups = it }, { error = it })
        onDispose { stop() }
    }
    Column(Modifier.fillMaxSize().padding(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("مجموعات وصال", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text("مجموعاتك ومحادثاتها", color = Muted, fontSize = 12.sp)
            }
            Button(onClick = { showCreate = true }, colors = ButtonDefaults.buttonColors(containerColor = Gold)) {
                Icon(Icons.Default.Add, null, tint = Color.Black)
                Text("إنشاء", color = Color.Black)
            }
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB), fontSize = 12.sp)
        if (groups.isEmpty()) {
            Spacer(Modifier.height(28.dp))
            Text("لا توجد مجموعات بعد. أنشئ مجموعة جديدة للبدء.", color = Muted)
        } else {
            LazyColumn {
                items(groups, key = { it.id }) { group ->
                    Row(Modifier.fillMaxWidth().clickable { onOpen(group) }.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar("مج", 48)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(group.name, color = Ink, fontWeight = FontWeight.Bold)
                            Text(group.lastMessage.ifBlank { "مجموعة جديدة" }, color = Muted, fontSize = 12.sp, maxLines = 1)
                        }
                        Text("${group.members.size} عضو", color = Muted, fontSize = 11.sp)
                    }
                    HorizontalDivider(color = Color(0xFFE6E9EB))
                }
            }
        }
    }
    if (showCreate) {
        AlertDialog(
            onDismissRequest = { if (!creating) showCreate = false },
            title = { Text("إنشاء مجموعة", color = Ink) },
            text = { OutlinedTextField(value = groupName, onValueChange = { groupName = it.take(60) }, label = { Text("اسم المجموعة") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = !creating, onClick = {
                    creating = true
                    WisalMessaging.createGroup(groupName) { _, problem ->
                        creating = false
                        if (problem == null) { groupName = ""; showCreate = false } else error = problem
                    }
                }) { Text(if (creating) "جارٍ الإنشاء..." else "إنشاء", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("إلغاء", color = Muted) } },
            containerColor = Panel
        )
    }
}

@Composable
fun GroupChatScreen(group: WisalGroup, onBack: () -> Unit) {
    val context = LocalContext.current
    val darkChat = MaterialTheme.colorScheme.background == Color(0xFF101A16)
    val gifImageLoader = remember(context) {
        ImageLoader.Builder(context).components {
            if (Build.VERSION.SDK_INT >= 28) add(ImageDecoderDecoder.Factory()) else add(GifDecoder.Factory())
        }.build()
    }
    var messages by remember(group.id) { mutableStateOf(emptyList<WisalMessage>()) }
    var draft by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var groupMessageToEdit by remember(group.id) { mutableStateOf<WisalMessage?>(null) }
    var groupEditDraft by remember(group.id) { mutableStateOf("") }
    var groupMessageToDelete by remember(group.id) { mutableStateOf<WisalMessage?>(null) }
    var groupMessageActionBusy by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var showMembers by remember { mutableStateOf(false) }
    var inviteUsername by remember { mutableStateOf("") }
    var inviteMessage by remember { mutableStateOf("") }
    var inviteBusy by remember { mutableStateOf(false) }
    var showAttachmentOptions by remember { mutableStateOf(false) }
    var uploadingAttachment by remember { mutableStateOf(false) }
    var groupVoiceRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var groupVoiceFile by remember { mutableStateOf<File?>(null) }
    var isRecordingGroupVoice by remember { mutableStateOf(false) }
    var startingGroupCall by remember { mutableStateOf(false) }
    var groupCallError by remember { mutableStateOf("") }
    val startGroupVoiceRecording: () -> Unit = {
        try {
            val file = File(context.cacheDir, "wisal-group-voice-${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioSamplingRate(44100)
            recorder.setAudioEncodingBitRate(96000)
            recorder.setOutputFile(file.absolutePath)
            recorder.prepare()
            recorder.start()
            groupVoiceFile = file
            groupVoiceRecorder = recorder
            isRecordingGroupVoice = true
            error = "جارٍ تسجيل رسالة المجموعة… اضغط إيقاف لإرسالها."
        } catch (problem: Exception) {
            runCatching { groupVoiceRecorder?.release() }
            groupVoiceRecorder = null
            isRecordingGroupVoice = false
            error = problem.localizedMessage ?: "تعذر بدء التسجيل. تحقق من إذن الميكروفون."
        }
    }
    val stopGroupVoiceRecording: () -> Unit = {
        val recorder = groupVoiceRecorder
        val file = groupVoiceFile
        if (recorder != null) {
            val stopped = runCatching { recorder.stop() }.isSuccess
            runCatching { recorder.release() }
            groupVoiceRecorder = null
            groupVoiceFile = null
            isRecordingGroupVoice = false
            if (stopped && file != null && file.exists() && file.length() > 0L) {
                uploadingAttachment = true
                WisalMessaging.sendGroupAttachment(
                    group.id, Uri.fromFile(file), "audio/mp4",
                    "group-voice-${System.currentTimeMillis()}.m4a",
                    onError = { error = it },
                    onComplete = { uploadingAttachment = false; file.delete(); if (error.startsWith("جارٍ")) error = "" }
                )
            } else {
                file?.delete()
                error = "لم يكتمل التسجيل. حاول مرة أخرى."
            }
        }
    }
    val groupVoicePermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startGroupVoiceRecording() else error = "يحتاج وصال إلى إذن الميكروفون لتسجيل الرسائل الصوتية."
    }
    DisposableEffect(group.id) {
        onDispose {
            groupVoiceRecorder?.let { recorder -> runCatching { recorder.stop() }; runCatching { recorder.release() } }
            groupVoiceFile?.delete()
        }
    }
    val attachmentPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            uploadingAttachment = true
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val fileName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: "مرفق"
            WisalMessaging.sendGroupAttachment(group.id, uri, mime, fileName,
                onError = { error = it },
                onComplete = { uploadingAttachment = false }
            )
        }
    }
    val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    fun launchGroupCall(audioOnly: Boolean) {
        if (startingGroupCall) return
        startingGroupCall = true
        groupCallError = ""
        WisalMessaging.getOrCreateGroupCallRoom(group.id) { room, problem ->
            startingGroupCall = false
            if (room == null) {
                groupCallError = problem ?: "تعذر بدء المكالمة الجماعية."
            } else {
                try {
                    val options = JitsiMeetConferenceOptions.Builder()
                        .setServerURL(URL("https://meet.jit.si"))
                        .setRoom(room)
                        .setAudioOnly(audioOnly)
                        .setAudioMuted(false)
                        .setVideoMuted(audioOnly)
                        .setFeatureFlag("welcomepage.enabled", false)
                        .setConfigOverride("requireDisplayName", true)
                        .build()
                    JitsiMeetActivity.launch(context, options)
                } catch (callError: Exception) {
                    groupCallError = callError.localizedMessage ?: "تعذر فتح شاشة المكالمة."
                }
            }
        }
    }
    var pendingGroupCallAudioOnly by remember(group.id) { mutableStateOf<Boolean?>(null) }
    val groupCallPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val audioOnly = pendingGroupCallAudioOnly
        if (audioOnly != null) {
            val required = if (audioOnly) listOf(Manifest.permission.RECORD_AUDIO)
                else listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            if (required.all { grants[it] == true }) {
                launchGroupCall(audioOnly)
            } else {
                groupCallError = if (audioOnly) {
                    "يلزم السماح للميكروفون لبدء المكالمة الجماعية."
                } else {
                    "يلزم السماح للميكروفون والكاميرا لبدء مكالمة الفيديو الجماعية."
                }
            }
        }
        pendingGroupCallAudioOnly = null
    }
    val startGroupCall: (Boolean) -> Unit = { audioOnly ->
        val required = if (audioOnly) arrayOf(Manifest.permission.RECORD_AUDIO)
            else arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        val missing = required.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            launchGroupCall(audioOnly)
        } else {
            pendingGroupCallAudioOnly = audioOnly
            groupCallPermissionLauncher.launch(missing.toTypedArray())
        }
    }
    var liveGroup by remember(group.id) { mutableStateOf(group) }
    DisposableEffect(group.id) {
        val registration = com.google.firebase.firestore.FirebaseFirestore.getInstance()
            .collection("groups").document(group.id)
            .addSnapshotListener { snapshot, problem ->
                if (problem == null && snapshot?.exists() == true) {
                    liveGroup = snapshot.toObject(WisalGroup::class.java)?.copy(id = group.id) ?: liveGroup
                }
            }
        onDispose { registration.remove() }
    }
    var firstGroupSnapshot by remember(group.id) { mutableStateOf(true) }
    var knownGroupMessageIds by remember(group.id) { mutableStateOf(emptySet<String>()) }
    DisposableEffect(group.id) {
        val stop = WisalMessaging.observeGroupMessages(group.id, { messages = it }, { error = it })
        onDispose { stop() }
    }
    LaunchedEffect(messages, group.id) {
        val currentIds = messages.map { it.id }.toSet()
        if (firstGroupSnapshot) {
            knownGroupMessageIds = currentIds
            firstGroupSnapshot = false
        } else {
            if (messages.any { it.id !in knownGroupMessageIds && it.senderId != uid }) {
                if (context.getSharedPreferences("wisal_settings", 0).getBoolean("message_sounds", true)) WisalMessaging.playMessageTone()
            }
            knownGroupMessageIds = currentIds
        }
        if (context.getSharedPreferences("wisal_settings", 0).getBoolean("read_receipts", true)) WisalMessaging.markGroupRead(group.id)
    }
    var emojiVisible by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().paint(painterResource(R.drawable.wisal_landscape_4k_q85), contentScale = ContentScale.Crop).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).background(Navy).padding(horizontal = 2.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(38.dp), onClick = onBack) { Icon(Icons.Default.ArrowForward, null, tint = Color.White) }
            Avatar("مج", 34)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(group.name, color = Gold, fontWeight = FontWeight.Bold)
                Text("${liveGroup.members.size} عضو · عرض الأعضاء", color = Color.White, fontSize = 11.sp, modifier = Modifier.clickable { showMembers = true })
            }
            IconButton(onClick = { startGroupCall(true) }, enabled = !startingGroupCall) {
                if (startingGroupCall) CircularProgressIndicator(Modifier.size(19.dp), color = Gold, strokeWidth = 2.dp)
                else Icon(Icons.Default.Call, contentDescription = "مكالمة صوتية جماعية", tint = Gold)
            }
            IconButton(onClick = { startGroupCall(false) }, enabled = !startingGroupCall) {
                Icon(Icons.Default.VideoCall, contentDescription = "مكالمة فيديو جماعية", tint = Gold)
            }
            if (liveGroup.createdBy == uid || uid in liveGroup.admins) {
                IconButton(onClick = { showInvite = true }) { Icon(Icons.Default.PersonAdd, null, tint = Gold) }
            }
        }
        if (groupCallError.isNotBlank()) Text(groupCallError, color = Color(0xFFD32F2F), fontSize = 11.sp, modifier = Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.92f)).padding(horizontal = 12.dp, vertical = 5.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 9.dp, vertical = 7.dp)) {
            items(messages, key = { it.id }) { msg ->
                val mine = msg.senderId == uid
                var groupItemActionsExpanded by remember(msg.id) { mutableStateOf(false) }
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.Start else Alignment.End) {
                    Text(if (mine) "أنت" else "عضو", color = Gold, fontSize = 10.sp)
                    Surface(color = if (mine) (if (darkChat) Color(0xFF174B32) else Color(0xFFD9FDD3)) else MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.padding(10.dp)) {
                            if (mine) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    Box {
                                        IconButton(onClick = { groupItemActionsExpanded = true }, modifier = Modifier.size(22.dp)) {
                                            Icon(Icons.Default.MoreVert, contentDescription = "إجراءات الرسالة", tint = Muted, modifier = Modifier.size(17.dp))
                                        }
                                        DropdownMenu(expanded = groupItemActionsExpanded, onDismissRequest = { groupItemActionsExpanded = false }) {
                                            if (msg.type == "text" && msg.mediaUrl.isBlank() && msg.createdAt > 0L && System.currentTimeMillis() - msg.createdAt <= 900_000L) {
                                                DropdownMenuItem(
                                                    text = { Text("تعديل") },
                                                    onClick = { groupItemActionsExpanded = false; groupEditDraft = msg.text; groupMessageToEdit = msg }
                                                )
                                            }
                                            DropdownMenuItem(
                                                text = { Text("حذف", color = Color(0xFFB3261E)) },
                                                onClick = { groupItemActionsExpanded = false; groupMessageToDelete = msg }
                                            )
                                        }
                                    }
                                }
                            }
                            if (msg.type == "audio" && msg.mediaUrl.isNotBlank()) {
                                WisalAudioMessage(msg.mediaUrl, mine)
                            } else if (msg.type == "image" && msg.mediaUrl.isNotBlank()) {
                                WisalMediaImage(
                                    mediaUrl = msg.mediaUrl, contentDescription = "صورة في المجموعة",
                                    modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 300.dp).clip(RoundedCornerShape(10.dp)),
                                    contentScale = ContentScale.Fit, imageLoader = gifImageLoader
                                )
                            } else if (msg.mediaUrl.isNotBlank()) {
                                TextButton(onClick = {
                                    downloadWisalMedia(context, msg.mediaUrl, msg.fileName.ifBlank { "wisal-file" }) { error = it }
                                }) {
                                    Icon(Icons.Default.AttachFile, null, tint = Gold)
                                    Text(msg.fileName.ifBlank { msg.text }, color = Ink)
                                }
                            } else {
                                Text(msg.text, Modifier.padding(3.dp), color = Ink)
                            }
                            if (mine) {
                                val readCount = msg.readBy.count { it != msg.senderId }
                                if (readCount > 0) {
                                    Text("✓✓  قرأها $readCount", color = Color(0xFF61C8FF), fontSize = 10.sp, modifier = Modifier.align(Alignment.End))
                                } else {
                                    Text("✓", color = Color(0xFFB8C6D8), fontSize = 10.sp, modifier = Modifier.align(Alignment.End))
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(7.dp))
            }
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFFFFB4AB), fontSize = 11.sp)
        if (emojiVisible) WisalEmojiPicker(onEmoji = { draft += it })
        Row(Modifier.fillMaxWidth().background(Navy).navigationBarsPadding().padding(horizontal = 5.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(modifier = Modifier.size(36.dp), onClick = { emojiVisible = !emojiVisible }) {
                Icon(Icons.Default.EmojiEmotions, contentDescription = "إيموجي", tint = Gold)
            }
            IconButton(modifier = Modifier.size(36.dp), enabled = !uploadingAttachment, onClick = { showAttachmentOptions = true }) {
                if (uploadingAttachment) CircularProgressIndicator(Modifier.size(18.dp), color = Gold, strokeWidth = 2.dp)
                else Icon(Icons.Default.AttachFile, contentDescription = "إرفاق", tint = Gold)
            }
            OutlinedTextField(value = draft, onValueChange = { draft = it }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), placeholder = { Text("اكتب رسالة للمجموعة...") }, singleLine = true)
            if (draft.isBlank()) {
                IconButton(modifier = Modifier.size(42.dp), enabled = !uploadingAttachment, onClick = {
                    if (isRecordingGroupVoice) stopGroupVoiceRecording()
                    else groupVoicePermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }) {
                    Icon(
                        if (isRecordingGroupVoice) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isRecordingGroupVoice) "إيقاف وإرسال التسجيل" else "تسجيل رسالة صوتية للمجموعة",
                        tint = if (isRecordingGroupVoice) Color(0xFFD32F2F) else Gold,
                        modifier = Modifier.size(27.dp)
                    )
                }
            } else {
                IconButton(modifier = Modifier.size(42.dp), onClick = {
                    val outgoing = draft
                    WisalMessaging.sendGroupText(group.id, outgoing, onError = { error = it }, onSent = { if (context.getSharedPreferences("wisal_settings", 0).getBoolean("message_sounds", true)) WisalMessaging.playMessageTone() })
                    draft = ""
                    emojiVisible = false
                }) { Icon(Icons.Default.Send, null, tint = Gold, modifier = Modifier.size(25.dp)) }
            }
        }
    }
    if (showAttachmentOptions) {
        AlertDialog(
            onDismissRequest = { showAttachmentOptions = false },
            title = { Text("إرفاق محتوى للمجموعة", color = Color.White) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("اختر نوع المرفق للمجموعة", color = Muted, fontSize = 12.sp)
                    listOf(Triple("الصور", "image/*", Icons.Default.PhotoLibrary), Triple("GIF متحرك", "image/gif", Icons.Default.Image), Triple("الفيديو", "video/*", Icons.Default.VideoLibrary), Triple("الصوت", "audio/*", Icons.Default.Headphones), Triple("المستندات", "*/*", Icons.Default.Description)).chunked(2).forEach { rowItems ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            rowItems.forEach { (label, mime, icon) ->
                                Surface(modifier = Modifier.weight(1f).height(82.dp).clickable { showAttachmentOptions = false; attachmentPicker.launch(mime) }, color = Color(0xFFF3F8F5), shape = RoundedCornerShape(14.dp)) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Icon(icon, contentDescription = label, tint = Navy2, modifier = Modifier.size(25.dp))
                                        Spacer(Modifier.height(5.dp)); Text(label, color = Ink, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAttachmentOptions = false }) { Text("إغلاق", color = Gold) } },
            containerColor = Panel
        )
    }
    if (showInvite) {
        AlertDialog(
            onDismissRequest = { showInvite = false },
            title = { Text("إضافة عضو", color = Color.White) },
            text = {
                Column {
                    Text("ابحث عن الشخص باسم المستخدم الفريد، مثل @mahmoud.", color = Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = inviteUsername,
                        onValueChange = { inviteUsername = it.take(21); inviteMessage = "" },
                        label = { Text("اسم المستخدم") },
                        placeholder = { Text("@mahmoud") },
                        singleLine = true
                    )
                    if (inviteMessage.isNotBlank()) Text(inviteMessage, color = Gold, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !inviteBusy && inviteUsername.trim().removePrefix("@").length >= 3,
                    onClick = {
                        inviteBusy = true
                        inviteMessage = "جارٍ البحث عن المستخدم…"
                        WisalMessaging.searchByUsername(inviteUsername) { profiles, searchProblem ->
                            val target = profiles.firstOrNull()
                            if (target == null) {
                                inviteBusy = false
                                inviteMessage = searchProblem ?: "لم يتم العثور على المستخدم."
                            } else {
                                WisalMessaging.addGroupMember(group.id, target.uid) { ok, problem ->
                                    inviteBusy = false
                                    inviteMessage = if (ok) "تمت إضافة @${target.username} إلى المجموعة." else (problem ?: "تعذرت الإضافة.")
                                    if (ok) inviteUsername = ""
                                }
                            }
                        }
                    }
                ) { Text(if (inviteBusy) "جارٍ البحث…" else "بحث وإضافة", color = Gold) }
            },
            dismissButton = { TextButton(onClick = { showInvite = false }) { Text("إغلاق", color = Muted) } },
            containerColor = Panel
        )
    }
    if (groupMessageToEdit != null) {
        val selectedMessage = groupMessageToEdit!!
        AlertDialog(
            onDismissRequest = { if (!groupMessageActionBusy) groupMessageToEdit = null },
            title = { Text("تعديل رسالة المجموعة", color = Ink) },
            text = {
                OutlinedTextField(
                    value = groupEditDraft,
                    onValueChange = { groupEditDraft = it.take(10_000) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6
                )
            },
            confirmButton = {
                TextButton(enabled = !groupMessageActionBusy && groupEditDraft.trim().isNotBlank() && groupEditDraft.trim() != selectedMessage.text,
                    onClick = {
                        groupMessageActionBusy = true
                        WisalMessaging.editGroupMessage(group.id, selectedMessage.id, groupEditDraft) { ok, problem ->
                            groupMessageActionBusy = false
                            if (ok) {
                                groupMessageToEdit = null
                                error = "تم تعديل الرسالة."
                            } else error = problem ?: "تعذر تعديل الرسالة."
                        }
                    }) { Text(if (groupMessageActionBusy) "جارٍ الحفظ…" else "حفظ") }
            },
            dismissButton = {
                TextButton(enabled = !groupMessageActionBusy, onClick = { groupMessageToEdit = null }) { Text("إلغاء") }
            },
            containerColor = Color.White
        )
    }
    if (groupMessageToDelete != null) {
        val selectedMessage = groupMessageToDelete!!
        AlertDialog(
            onDismissRequest = { if (!groupMessageActionBusy) groupMessageToDelete = null },
            title = { Text("حذف رسالة المجموعة", color = Ink) },
            text = { Text("هل تريد حذف هذه الرسالة من المجموعة؟", color = Muted) },
            confirmButton = {
                TextButton(enabled = !groupMessageActionBusy, onClick = {
                    groupMessageActionBusy = true
                    WisalMessaging.deleteGroupMessage(group.id, selectedMessage.id) { ok, problem ->
                        groupMessageActionBusy = false
                        groupMessageToDelete = null
                        error = if (ok) "تم حذف الرسالة." else (problem ?: "تعذر حذف الرسالة.")
                    }
                }) { Text(if (groupMessageActionBusy) "جارٍ الحذف…" else "حذف", color = Color(0xFFB3261E)) }
            },
            dismissButton = {
                TextButton(enabled = !groupMessageActionBusy, onClick = { groupMessageToDelete = null }) { Text("إلغاء") }
            },
            containerColor = Color.White
        )
    }
    if (showMembers) GroupMembersDialog(group = liveGroup, onDismiss = { showMembers = false }, onLeft = { showMembers = false; onBack() })
}

@Composable
fun GroupMembersDialog(group: WisalGroup, onDismiss: () -> Unit, onLeft: () -> Unit = {}) {
    var profiles by remember(group.id) { mutableStateOf(emptyMap<String, WisalPublicProfile>()) }
    val admins = remember(group.id) { androidx.compose.runtime.mutableStateListOf<String>().apply { addAll(group.admins.ifEmpty { listOf(group.createdBy) }) } }
    var loading by remember(group.id) { mutableStateOf(true) }
    var adminFeedback by remember { mutableStateOf("") }
    var memberPendingRemoval by remember { mutableStateOf<String?>(null) }
    var confirmLeave by remember { mutableStateOf(false) }
    var groupActionBusy by remember { mutableStateOf(false) }
    val myUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    LaunchedEffect(group.id, group.members) {
        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
        val memberIds = group.members.distinct()
        val chunks = memberIds.chunked(30)
        val loadedProfiles = coroutineScope {
            chunks.map { uidChunk ->
                async {
                    runCatching {
                        db.collection("publicProfiles")
                            .whereIn(com.google.firebase.firestore.FieldPath.documentId(), uidChunk)
                            .get()
                            .await()
                            .documents
                            .mapNotNull { document ->
                                document.toObject(WisalPublicProfile::class.java)
                                    ?.copy(uid = document.id)
                            }
                    }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten()
        }
        profiles = loadedProfiles.associateBy { it.uid }
        loading = false
    }
    if (memberPendingRemoval != null) {
        val targetUid = memberPendingRemoval!!
        AlertDialog(
            onDismissRequest = { if (!groupActionBusy) memberPendingRemoval = null },
            title = { Text("إزالة عضو", color = Ink) },
            text = { Text("هل تريد إزالة هذا العضو من المجموعة؟ لن يتمكن من قراءة الرسائل الجديدة.", color = Muted) },
            confirmButton = {
                TextButton(enabled = !groupActionBusy, onClick = {
                    groupActionBusy = true
                    WisalMessaging.removeGroupMember(group.id, targetUid) { ok, problem ->
                        groupActionBusy = false
                        memberPendingRemoval = null
                        adminFeedback = if (ok) "تمت إزالة العضو من المجموعة." else (problem ?: "تعذرت إزالة العضو.")
                    }
                }) { Text(if (groupActionBusy) "جارٍ التنفيذ…" else "إزالة", color = Color(0xFFB3261E)) }
            },
            dismissButton = {
                TextButton(enabled = !groupActionBusy, onClick = { memberPendingRemoval = null }) { Text("إلغاء", color = Muted) }
            },
            containerColor = Color.White
        )
    }
    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { if (!groupActionBusy) confirmLeave = false },
            title = { Text("مغادرة المجموعة", color = Ink) },
            text = { Text("ستختفي المجموعة من قائمتك ولن تتمكن من متابعة رسائلها الجديدة.", color = Muted) },
            confirmButton = {
                TextButton(enabled = !groupActionBusy, onClick = {
                    groupActionBusy = true
                    WisalMessaging.leaveGroup(group.id) { ok, problem ->
                        groupActionBusy = false
                        confirmLeave = false
                        if (ok) onLeft() else adminFeedback = problem ?: "تعذرت مغادرة المجموعة."
                    }
                }) { Text(if (groupActionBusy) "جارٍ التنفيذ…" else "مغادرة", color = Color(0xFFB3261E)) }
            },
            dismissButton = {
                TextButton(enabled = !groupActionBusy, onClick = { confirmLeave = false }) { Text("إلغاء", color = Muted) }
            },
            containerColor = Color.White
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("أعضاء ${group.name}", color = Ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 380.dp)) {
                Text("${group.members.size} عضو", color = Muted, fontSize = 12.sp)
                if (adminFeedback.isNotBlank()) Text(adminFeedback, color = Navy2, fontSize = 11.sp)
                if (loading) CircularProgressIndicator(color = Navy2, modifier = Modifier.padding(18.dp))
                else LazyColumn {
                    items(group.members, key = { it }) { memberId ->
                        val profile = profiles[memberId]
                        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AvatarFor(profile?.displayName?.ifBlank { "عضو" } ?: "عضو", 42, profile?.photoUrl.orEmpty())
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(profile?.displayName?.ifBlank { "مستخدم وصال" } ?: "مستخدم وصال", color = Ink, fontWeight = FontWeight.SemiBold)
                                Text(if (memberId == group.createdBy) "منشئ المجموعة · مشرف" else if (memberId in admins) "مشرف" else "عضو", color = if (memberId == group.createdBy || memberId in admins) Navy2 else Muted, fontSize = 11.sp)
                            }
                            if (myUid == group.createdBy && memberId != group.createdBy) {
                                TextButton(onClick = {
                                    val promote = memberId !in admins
                                    WisalMessaging.setGroupAdmin(group.id, memberId, promote) { ok, problem ->
                                        if (ok) {
                                            if (promote && memberId !in admins) admins.add(memberId)
                                            if (!promote) admins.remove(memberId)
                                            adminFeedback = if (promote) "تم تعيين العضو مشرفاً." else "تم إلغاء صلاحية المشرف."
                                        } else adminFeedback = problem ?: "تعذر تحديث الصلاحية."
                                    }
                                }) { Text(if (memberId in admins) "إلغاء الإشراف" else "تعيين مشرف", color = Navy2, fontSize = 10.sp) }
                            }
                            if ((myUid == group.createdBy || (myUid in group.admins && memberId !in group.admins)) &&
                                memberId != group.createdBy && memberId != myUid
                            ) {
                                TextButton(
                                    enabled = !groupActionBusy,
                                    onClick = { memberPendingRemoval = memberId }
                                ) { Text("إزالة", color = Color(0xFFB3261E), fontSize = 10.sp) }
                            }
                            if (memberId == myUid && myUid != group.createdBy) {
                                TextButton(
                                    enabled = !groupActionBusy,
                                    onClick = { confirmLeave = true }
                                ) { Text("مغادرة المجموعة", color = Color(0xFFB3261E), fontSize = 10.sp) }
                            }
                        }
                        HorizontalDivider(color = Color(0xFFE9EEEB))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("إغلاق", color = Navy2) } },
        containerColor = Color.White
    )
}

@Composable
fun ContactsPage(onOpen: (Person) -> Unit) {
    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
    var contacts by remember { mutableStateOf(emptyList<PhoneContact>()) }
    var matches by remember { mutableStateOf(emptyList<WisalMessaging.ContactMatch>()) }
    var loading by remember { mutableStateOf(false) }
    var matching by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var refreshKey by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        if (!granted) problem = "لم تسمح لوصال بالوصول إلى جهات الاتصال. يمكنك تفعيل الإذن من إعدادات الهاتف."
    }

    LaunchedEffect(hasPermission, refreshKey) {
        if (hasPermission) {
            loading = true
            matching = false
            problem = ""
            val found = withContext(Dispatchers.IO) {
                val result = linkedMapOf<String, PhoneContact>()
                val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
                runCatching {
                    context.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE LOCALIZED ASC")?.use { cursor ->
                        val nameColumn = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                        val numberColumn = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                        while (cursor.moveToNext()) {
                            val name = cursor.getString(nameColumn).orEmpty().trim()
                            val number = cursor.getString(numberColumn).orEmpty().trim()
                            val key = number.filter { it.isDigit() || it == '+' }
                            if (name.isNotBlank() && key.isNotBlank()) result.putIfAbsent(key, PhoneContact(name, number))
                        }
                    }
                }.onFailure { problem = it.localizedMessage ?: "تعذر قراءة جهات الاتصال." }
                result.values.toList()
            }
            contacts = found
            loading = false
            if (found.isNotEmpty()) {
                // Re-register the signed-in, verified phone whenever Contacts opens.
                // This repairs accounts whose first registration happened before the Worker fix.
                WisalMessaging.registerPhoneForContacts { ok, error ->
                    if (!ok) android.util.Log.w("WisalContacts", "Phone index refresh pending: ${error ?: "unknown"}")
                }
                matching = true
                val util = com.google.i18n.phonenumbers.PhoneNumberUtil.getInstance()
                val region = java.util.Locale.getDefault().country.ifBlank { "TR" }
                val normalized = found.mapNotNull { contact ->
                    runCatching {
                        val parsed = util.parse(contact.number, region)
                        if (util.isValidNumber(parsed)) util.format(parsed, com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat.E164) else null
                    }.getOrNull()
                }.distinct()
                WisalMessaging.matchContacts(normalized) { result, error ->
                    matches = result
                    matching = false
                    if (error != null) problem = error
                }
            } else {
                matches = emptyList()
            }
        }
    }

    val filtered = contacts.filter { it.name.contains(query, true) || it.number.contains(query) }
    val util = com.google.i18n.phonenumbers.PhoneNumberUtil.getInstance()
    val region = java.util.Locale.getDefault().country.ifBlank { "TR" }
    fun normalizedPhone(number: String): String = runCatching {
        val parsed = util.parse(number, region)
        if (util.isValidNumber(parsed)) util.format(parsed, com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberFormat.E164) else ""
    }.getOrDefault("")
    val matchesByPhone = matches.associateBy { it.phone }
    val matchedContacts = filtered.filter { normalizedPhone(it.number) in matchesByPhone }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("جهات اتصال هاتفك", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("اعثر على الأشخاص الذين يستخدمون وصال", color = Muted, fontSize = 12.sp)
            }
            IconButton(onClick = { if (hasPermission) refreshKey++ else permissionLauncher.launch(Manifest.permission.READ_CONTACTS) }) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث", tint = Navy2)
            }
        }
        if (!hasPermission) {
            Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Contacts, contentDescription = null, tint = Navy2, modifier = Modifier.size(54.dp))
                Spacer(Modifier.height(12.dp))
                Text("اعثر على أصدقائك من دفتر الهاتف", color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(8.dp))
                Text("يحتاج وصال إلى إذن جهات الاتصال لمطابقة الأرقام مع الحسابات الموثّقة.", color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.READ_CONTACTS) }, colors = ButtonDefaults.buttonColors(containerColor = Gold)) {
                    Text("السماح بالوصول إلى جهات الاتصال", color = Color.Black)
                }
            }
        } else {
            OutlinedTextField(value = query, onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                placeholder = { Text("ابحث في جهات اتصال هاتفك", color = Muted) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = Navy2) },
                singleLine = true, shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = MaterialTheme.colorScheme.onSurface, unfocusedTextColor = MaterialTheme.colorScheme.onSurface, focusedBorderColor = Gold, unfocusedBorderColor = Color(0xFFE3E8E6), focusedContainerColor = Color.White, unfocusedContainerColor = Color.White)
            )
            if (loading || matching) {
                Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Navy2)
                }
                Text(if (loading) "جارٍ قراءة جهات الاتصال…" else "جارٍ البحث عن مستخدمي وصال…", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
            }
            LazyColumn {
                item { Text("يستخدمون وصال (${matchedContacts.size})", color = Navy2, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp)) }
                items(matchedContacts, key = { "match_${it.number}" }) { contact ->
                    val profile = matchesByPhone[normalizedPhone(contact.number)]
                    Row(Modifier.fillMaxWidth().clickable {
                        if (profile != null) WisalMessaging.ensureChat(profile.uid, onReady = {
                            onOpen(Person(profile.displayName.ifBlank { contact.name }, "", "", contact.name.take(1), uid = profile.uid, photoUrl = profile.photoUrl, phoneNumber = profile.phone))
                        }, onError = { problem = it })
                    }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        AvatarFor(contact.name, 44, profile?.photoUrl.orEmpty())
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(profile?.displayName?.ifBlank { contact.name } ?: contact.name, color = Ink, fontWeight = FontWeight.SemiBold)
                            Text("متصل بوصال", color = Muted, fontSize = 12.sp)
                        }
                        Text("محادثة", color = Navy2, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = Color(0xFFE9EEEB))
                }
                item { Text("دعوة إلى وصال (${filtered.size - matchedContacts.size})", color = Navy2, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 6.dp)) }
                items(filtered.filterNot { c -> matchedContacts.any { it.number == c.number } }, key = { "invite_${it.number}" }) { contact ->
                    Row(Modifier.fillMaxWidth().clickable {
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, "مرحباً ${contact.name}، جرّب تطبيق وصال WISAL للمحادثات: https://play.google.com/store/apps/details?id=com.wisal.app")
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "دعوة " + contact.name + " إلى وصال"))
                    }.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(44.dp).background(Color(0xFFE6F4EC), CircleShape), contentAlignment = Alignment.Center) {
                            Text(contact.name.take(1), color = Navy2, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(contact.name, color = Ink, fontWeight = FontWeight.SemiBold)
                            Text("غير مسجل في وصال", color = Muted, fontSize = 12.sp)
                        }
                        Text("دعوة", color = Navy2, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = Color(0xFFE9EEEB))
                }
            }
            if (problem.isNotBlank()) Text(problem, color = Color(0xFFD32F2F), fontSize = 12.sp, modifier = Modifier.padding(12.dp))
        }
    }
}

private fun startCallFromHistory(
    context: android.content.Context,
    targetUid: String,
    callType: String,
    onError: (String?) -> Unit
) {
    WisalCalls.create(targetUid, callType) { call, problem ->
        if (call == null) {
            onError(problem ?: "تعذر إعادة الاتصال.")
        } else {
            try {
                val options = JitsiMeetConferenceOptions.Builder()
                    .setServerURL(URL("https://meet.jit.si"))
                    .setRoom(call.room)
                    .setAudioOnly(call.type == "audio")
                    .setAudioMuted(false)
                    .setVideoMuted(call.type == "audio")
                    .setFeatureFlag("welcomepage.enabled", false)
                    .setConfigOverride("requireDisplayName", true)
                    .build()
                WisalCalls.markActiveCall(call.id)
                JitsiMeetActivity.launch(context, options)
            } catch (error: Exception) {
                WisalCalls.updateStatus(call.id, "missed")
                onError(error.localizedMessage ?: "تعذر فتح شاشة المكالمة.")
            }
        }
    }
}

@Composable
fun WisalSettingsDialog(onDismiss: () -> Unit, onSignOut: () -> Unit) {
    val account = FirebaseAuth.getInstance().currentUser
    val context = LocalContext.current
    val settingsPrefs = remember { context.getSharedPreferences("wisal_settings", 0) }
    var soundsEnabled by remember { mutableStateOf(settingsPrefs.getBoolean("message_sounds", true)) }
    var readReceiptsEnabled by remember { mutableStateOf(settingsPrefs.getBoolean("read_receipts", true)) }
    var section by remember { mutableStateOf("") }
    var confirmSignOut by remember { mutableStateOf(false) }
    var reportCategory by remember { mutableStateOf("مشكلة في التطبيق") }
    var reportMessage by remember { mutableStateOf("") }
    var reportSending by remember { mutableStateOf(false) }
    var reportFeedback by remember { mutableStateOf("") }
    var callHistory by remember(account?.uid) { mutableStateOf(emptyList<WisalCall>()) }
    var callHistoryError by remember { mutableStateOf("") }
    var pendingRedial by remember { mutableStateOf<Pair<String, String>?>(null) }
    var redialError by remember { mutableStateOf("") }
    val redialPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val request = pendingRedial
        if (request != null) {
            val (targetUid, callType) = request
            val required = if (callType == "video") listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                else listOf(Manifest.permission.RECORD_AUDIO)
            if (required.all { grants[it] == true }) {
                startCallFromHistory(context, targetUid, callType) { redialError = it.orEmpty() }
            } else {
                redialError = if (callType == "video") "يلزم السماح للميكروفون والكاميرا لمكالمة الفيديو."
                    else "يلزم السماح للميكروفون لإجراء المكالمة."
            }
            pendingRedial = null
        }
    }
    fun requestRedial(call: WisalCall) {
        val targetUid = if (call.callerUid == account?.uid) call.receiverUid else call.callerUid
        val required = if (call.type == "video") arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            else arrayOf(Manifest.permission.RECORD_AUDIO)
        val missing = required.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        if (targetUid.isBlank()) {
            redialError = "تعذر تحديد الطرف الآخر في هذه المكالمة."
        } else if (missing.isNotEmpty()) {
            pendingRedial = targetUid to call.type
            redialPermissionLauncher.launch(missing.toTypedArray())
        } else {
            startCallFromHistory(context, targetUid, call.type) { redialError = it.orEmpty() }
        }
    }
    var blockedUsers by remember(account?.uid) { mutableStateOf(emptyList<WisalBlockedUser>()) }
    var blockedUsersError by remember { mutableStateOf("") }
    var unblockFeedback by remember { mutableStateOf("") }
    DisposableEffect(account?.uid, section) {
        if (account == null || section != "سجل المكالمات") {
            onDispose { }
        } else {
            val callsRef = com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("calls")
            var outgoing = emptyList<WisalCall>()
            var incoming = emptyList<WisalCall>()
            fun publishHistory() {
                callHistory = (outgoing + incoming).distinctBy { it.id }.sortedByDescending { it.createdAt }
            }
            val outgoingListener = callsRef.whereEqualTo("callerUid", account.uid)
                .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(30)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) callHistoryError = error.localizedMessage ?: "تعذر تحميل سجل المكالمات."
                    else {
                        outgoing = snapshot?.documents.orEmpty().mapNotNull { doc ->
                            doc.toObject(WisalCall::class.java)?.copy(id = doc.id)
                        }
                        publishHistory()
                    }
                }
            val incomingListener = callsRef.whereEqualTo("receiverUid", account.uid)
                .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING)
                .limit(30)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) callHistoryError = error.localizedMessage ?: "تعذر تحميل سجل المكالمات."
                    else {
                        incoming = snapshot?.documents.orEmpty().mapNotNull { doc ->
                            doc.toObject(WisalCall::class.java)?.copy(id = doc.id)
                        }
                        publishHistory()
                    }
                }
            onDispose {
                outgoingListener.remove()
                incomingListener.remove()
            }
        }
    }
    DisposableEffect(account?.uid, section) {
        if (account == null || section != "المستخدمون المحظورون") {
            onDispose { }
        } else {
            val stop = WisalMessaging.observeBlockedUsers(
                onChange = {
                    blockedUsers = it
                    blockedUsersError = ""
                },
                onError = { blockedUsersError = it }
            )
            onDispose { stop() }
        }
    }
    val options = listOf(
        Triple("الحساب", "إعدادات الأمان ومعلومات الحساب", Icons.Default.Key),
        Triple("الخصوصية", "التحكم في ظهورك وإيصالات القراءة", Icons.Default.Lock),
        Triple("المحادثات", "خلفيات المحادثات والرسائل والوسائط", Icons.Default.Chat),
        Triple("الإشعارات", "أصوات الرسائل والتنبيهات", Icons.Default.Notifications),
        Triple("سجل المكالمات", "المكالمات الواردة والصادرة", Icons.Default.Call),
        Triple("المساعدة", "مركز المساعدة والتواصل معنا", Icons.Default.Help),
        Triple("الإبلاغ عن مشكلة", "أخبرنا عن مشكلة تواجهك", Icons.Default.BugReport)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (section.isBlank()) "إعدادات وصال" else section, color = Ink, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (section.isBlank()) {
                    Row(
                        Modifier.fillMaxWidth().background(Color(0xFFF0F8F3), RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(54.dp).background(Color(0xFFD8F0E1), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Person, contentDescription = null, tint = Navy2, modifier = Modifier.size(30.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(account?.displayName?.takeIf { it.isNotBlank() } ?: "حساب وصال", color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(account?.email ?: account?.phoneNumber ?: "ملفك الشخصي", color = Muted, fontSize = 12.sp)
                            Text("معرّف: ${account?.uid?.take(10) ?: "غير متاح"}…", color = Muted, fontSize = 10.sp)
                        }
                        Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = Muted)
                    }
                    Spacer(Modifier.height(8.dp))
                    options.forEach { (name, subtitle, icon) ->
                        TextButton(
                            onClick = { section = name },
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 9.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(42.dp).background(Color(0xFFF0F8F3), CircleShape), contentAlignment = Alignment.Center) {
                                    Icon(icon, contentDescription = null, tint = Navy2)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(name, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(subtitle, color = Muted, fontSize = 11.sp)
                                }
                                Icon(Icons.Default.ChevronLeft, contentDescription = null, tint = Muted, modifier = Modifier.size(18.dp))
                            }
                        }
                        HorizontalDivider(color = Color(0xFFF0F2F1))
                    }
                    Text("ASTOH  •  WISAL", color = Navy2, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = TextAlign.Center)
                } else {
                    when (section) {
                        "الحساب" -> {
                            Text("رقم الهاتف: ${account?.phoneNumber ?: "غير متاح"}", color = Ink)
                            Text("يمكنك تغيير اسمك وصورتك من صفحة «حسابي». لا تشارك رمز التحقق مع أي شخص.", color = Muted, fontSize = 13.sp)
                        }
                        "الخصوصية" -> {
                            Text("لا نعرض رقم هاتفك في البحث العام؛ يظهر اسمك وصورتك العامة فقط.", color = Ink, fontSize = 13.sp)
                            Text("إيصالات القراءة تُحدّث عند فتح المحادثة. يمكنك إيقافها من هنا.", color = Muted, fontSize = 12.sp)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("إيصالات القراءة", color = Ink, fontWeight = FontWeight.SemiBold)
                                    Text("إيقافها يمنع إرسال علامة القراءة للآخرين.", color = Muted, fontSize = 11.sp)
                                }
                                Switch(checked = readReceiptsEnabled, onCheckedChange = { enabled ->
                                    readReceiptsEnabled = enabled
                                    settingsPrefs.edit().putBoolean("read_receipts", enabled).apply()
                                })
                            }
                            TextButton(
                                onClick = { unblockFeedback = ""; section = "المستخدمون المحظورون" },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Block, contentDescription = null, tint = Navy2)
                                Spacer(Modifier.width(7.dp))
                                Text("إدارة المستخدمين المحظورين", color = Navy2)
                            }
                            Text("التشفير الطرفي الكامل غير متاح حالياً.", color = Muted, fontSize = 12.sp)
                        }
                        "المستخدمون المحظورون" -> {
                            TextButton(onClick = { section = "الخصوصية" }) {
                                Icon(Icons.Default.ArrowBack, contentDescription = null, tint = Navy2)
                                Spacer(Modifier.width(5.dp))
                                Text("العودة إلى الخصوصية", color = Navy2)
                            }
                            Text("لن يستطيع الحساب المحظور بدء محادثة خاصة أو إرسال رسائل إليك بعد نشر قواعد Firestore المحدّثة.", color = Muted, fontSize = 12.sp)
                            if (blockedUsersError.isNotBlank()) {
                                Text(blockedUsersError, color = Color(0xFFB3261E), fontSize = 12.sp)
                            } else if (blockedUsers.isEmpty()) {
                                Text("لا توجد حسابات محظورة.", color = Muted, fontSize = 13.sp)
                            } else {
                                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                                    items(blockedUsers, key = { it.uid }) { blocked ->
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            AvatarFor(blocked.displayName.ifBlank { "مستخدم وصال" }, 40, blocked.photoUrl)
                                            Spacer(Modifier.width(9.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(blocked.displayName.ifBlank { "مستخدم وصال" }, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                                Text("@${blocked.uid.take(8)}", color = Muted, fontSize = 10.sp)
                                            }
                                            TextButton(onClick = {
                                                WisalMessaging.unblockUser(blocked.uid) { ok, problem ->
                                                    unblockFeedback = if (ok) "تم إلغاء حظر المستخدم." else (problem ?: "تعذر إلغاء الحظر.")
                                                }
                                            }) { Text("إلغاء الحظر", color = Navy2, fontSize = 11.sp) }
                                        }
                                        HorizontalDivider(color = Color(0xFFF0F2F1))
                                    }
                                }
                            }
                            if (unblockFeedback.isNotBlank()) Text(unblockFeedback, color = if (unblockFeedback.startsWith("تم")) Navy2 else Color(0xFFB3261E), fontSize = 11.sp)
                        }
                        "المحادثات" -> {
                            Text("خلفية الطيور والرسائل أصبحت الخلفية الافتراضية للمحادثات والمجموعات. يمكنك تغيير خلفية المحادثة من زر الخلفية أعلى الشاشة.", color = Ink, fontSize = 13.sp)
                            Text("يمكنك إرسال الصور والفيديو والملفات والرسائل الصوتية وصور GIF المتحركة من زر الإرفاق.", color = Muted, fontSize = 12.sp)
                            Text("حد رفع الملف الحالي 25 ميغابايت.", color = Muted, fontSize = 12.sp)
                        }
                        "سجل المكالمات" -> {
                            Text("سجل مكالماتك الصوتية والمرئية محفوظ في حسابك.", color = Muted, fontSize = 12.sp)
                            if (callHistoryError.isNotBlank()) {
                                Text(callHistoryError, color = Color(0xFFD32F2F), fontSize = 12.sp)
                            }
                            if (redialError.isNotBlank()) {
                                Text(redialError, color = Color(0xFFD32F2F), fontSize = 12.sp)
                            }
                            if (callHistoryError.isBlank() && callHistory.isEmpty()) {
                                Text("لا توجد مكالمات مسجلة حتى الآن.", color = Muted, fontSize = 13.sp)
                            } else {
                                callHistory.take(30).forEach { call ->
                                    val outgoing = call.callerUid == account?.uid
                                    val direction = if (outgoing) "صادرة" else "واردة"
                                    val kind = if (call.type == "video") "فيديو" else "صوتية"
                                    val status = when (call.status) {
                                        "accepted" -> "تم الرد"
                                        "rejected" -> "مرفوضة"
                                        "ended" -> "انتهت"
                                        "missed" -> "فائتة"
                                        else -> "ترن"
                                    }
                                    val date = java.text.SimpleDateFormat("dd/MM  HH:mm", java.util.Locale.getDefault())
                                        .format(java.util.Date(call.createdAt))
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            if (call.type == "video") Icons.Default.Videocam else Icons.Default.Call,
                                            contentDescription = null,
                                            tint = if (call.status == "missed" || call.status == "rejected") Color(0xFFD32F2F) else Navy2
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text("مكالمة $kind $direction", color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                            Text("$status • $date", color = Muted, fontSize = 11.sp)
                                        }
                                        IconButton(onClick = { requestRedial(call) }, modifier = Modifier.size(38.dp)) {
                                            Icon(
                                                if (call.type == "video") Icons.Default.Videocam else Icons.Default.Call,
                                                contentDescription = "إعادة الاتصال",
                                                tint = Navy2
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = Color(0xFFF0F2F1))
                                }
                            }
                        }
                        "الإشعارات" -> {
                            Text("اسمح بإشعارات WISAL من إعدادات أندرويد حتى يتمكن الهاتف من عرض التنبيهات.", color = Ink, fontSize = 13.sp)
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("صوت الرسائل", color = Ink, fontWeight = FontWeight.SemiBold)
                                    Text("تشغيل أو إيقاف صوت التنبيه داخل وصال.", color = Muted, fontSize = 11.sp)
                                }
                                Switch(checked = soundsEnabled, onCheckedChange = { enabled ->
                                    soundsEnabled = enabled
                                    settingsPrefs.edit().putBoolean("message_sounds", enabled).apply()
                                })
                            }
                            Text("وصول إشعارات الخلفية يعتمد أيضاً على إعداد خدمة الإرسال في الخادم، لذلك لا نعلنها مكتملة قبل اختبارها.", color = Muted, fontSize = 12.sp)
                        }
                        "المساعدة" -> {
                            Text("• لبدء محادثة: افتح جهات الاتصال واختر شخصاً يستخدم وصال.\n\n• لتغيير صورتك واسمك: افتح صفحة «حسابي».\n\n• للمجموعات: افتح مجموعة واضغط على عدد الأعضاء لعرض الأعضاء والمشرفين.\n\n• لإرسال صوت أو صورة أو GIF: استخدم زر المرفقات أو الميكروفون بجانب مربع الكتابة.\n\n• لتغيير خلفية محادثة: اضغط رمز الخلفية في أعلى المحادثة.", color = Ink, fontSize = 13.sp)
                        }
                        "الإبلاغ عن مشكلة" -> {
                            Text("اكتب وصفاً واضحاً للمشكلة. سيُحفظ البلاغ في قاعدة بيانات وصال ليتمكن مسؤول التطبيق من مراجعته.", color = Muted, fontSize = 12.sp)
                            OutlinedTextField(value = reportCategory, onValueChange = { reportCategory = it.take(60) }, modifier = Modifier.fillMaxWidth(), label = { Text("نوع المشكلة") }, singleLine = true)
                            OutlinedTextField(value = reportMessage, onValueChange = { reportMessage = it.take(2000) }, modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp), label = { Text("اشرح المشكلة") }, minLines = 3)
                            if (reportFeedback.isNotBlank()) Text(reportFeedback, color = if (reportFeedback.startsWith("تم")) Navy2 else Color(0xFFD32F2F), fontSize = 12.sp)
                            Button(
                                onClick = {
                                    reportSending = true
                                    WisalMessaging.submitSupportReport(reportCategory, reportMessage) { ok, problem ->
                                        reportSending = false
                                        reportFeedback = if (ok) {
                                            reportMessage = ""
                                            "تم حفظ البلاغ بنجاح."
                                        } else problem ?: "تعذر إرسال البلاغ."
                                    }
                                },
                                enabled = !reportSending && reportCategory.trim().length >= 2 && reportMessage.trim().length >= 10,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = Navy2)
                            ) {
                                if (reportSending) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                                else Text("إرسال البلاغ", color = Color.White)
                            }
                        }
                    }
                }
                if (confirmSignOut) Text("هل تريد تسجيل الخروج من هذا الحساب؟", color = Color(0xFFD32F2F))
            }
        },
        confirmButton = {
            if (confirmSignOut) TextButton(onClick = onSignOut) { Text("تأكيد الخروج", color = Color(0xFFD32F2F)) }
            else if (section.isNotBlank()) TextButton(onClick = { section = "" }) { Text("رجوع", color = Navy) }
            else TextButton(onClick = { confirmSignOut = true }) { Text("تسجيل الخروج", color = Color(0xFFD32F2F)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (section.isBlank()) "إغلاق" else "إغلاق الإعدادات", color = Navy) } },
        containerColor = Color.White,
        titleContentColor = Ink,
        textContentColor = Ink
    )
}

@Composable
fun SearchUsersPage(onOpen: (Person) -> Unit) {
    var username by remember { mutableStateOf("") }
    var results by remember { mutableStateOf(emptyList<WisalPublicProfile>()) }
    var searching by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("ابحث عن أصدقائك باستخدام اسم المستخدم الفريد مثل @mahmoud.") }
    Column(Modifier.fillMaxSize().background(Color.White).padding(16.dp)) {
        Text("العثور على مستخدم", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("اكتب اسم المستخدم الذي يبدأ بـ @ أو بدونه.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = username, onValueChange = { username = it.take(21) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("اسم المستخدم") }, placeholder = { Text("@mahmoud") },
            leadingIcon = { Icon(Icons.Default.Search, null, tint = Navy2) }
        )
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                searching = true
                results = emptyList()
                WisalMessaging.searchByUsername(username) { found, problem ->
                    results = found
                    searching = false
                    feedback = problem.orEmpty()
                }
            },
            enabled = !searching && username.trim().removePrefix("@").length >= 3,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Gold)
        ) {
            if (searching) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
            else Text("بحث", color = Color.Black)
        }
        if (feedback.isNotBlank()) Text(feedback, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
        LazyColumn {
            items(results, key = { it.uid }) { profile ->
                val name = profile.displayName.ifBlank { "مستخدم وصال" }
                Row(
                    Modifier.fillMaxWidth().clickable {
                        WisalMessaging.ensureChat(profile.uid, onReady = {
                            onOpen(Person(name, "ابدأ المحادثة الآن", "", name.take(2), uid = profile.uid, photoUrl = profile.photoUrl))
                        }, onError = { feedback = it })
                    }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AvatarFor(name, 48, profile.photoUrl)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(name, color = Ink, fontWeight = FontWeight.SemiBold)
                        Text("@${profile.username}", color = Navy2, fontSize = 12.sp)
                    }
                    Text("مراسلة", color = Navy2, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
                HorizontalDivider(color = Color(0xFFE9EEEB))
            }
        }
    }
}

@Composable
fun ProfilePage() {
    val user = FirebaseAuth.getInstance().currentUser
    val context = LocalContext.current
    var displayName by remember(user?.uid) { mutableStateOf(user?.displayName.orEmpty()) }
    var username by remember(user?.uid) { mutableStateOf("") }
    var photoUrl by remember(user?.uid) { mutableStateOf(user?.photoUrl?.toString().orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var photoSaving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }
    LaunchedEffect(user?.uid) {
        if (user != null) {
            com.google.firebase.firestore.FirebaseFirestore.getInstance().collection("publicProfiles").document(user.uid).get()
                .addOnSuccessListener { username = it.getString("username").orEmpty() }
        }
    }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            photoSaving = true
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            WisalMessaging.updateMyPhoto(uri, mime, "wisal-profile-${System.currentTimeMillis()}.jpg", displayName) { ok, result ->
                photoSaving = false
                if (ok) {
                    photoUrl = result.orEmpty()
                    feedback = "تم تحديث صورتك الشخصية."
                } else feedback = result ?: "تعذر تغيير الصورة."
            }
        }
    }
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.height(16.dp))
        AvatarFor(displayName.take(2).ifBlank { "وص" }, 96, photoUrl)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { photoPicker.launch("image/*") }, enabled = !photoSaving) {
            if (photoSaving) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            else Icon(Icons.Default.PhotoCamera, contentDescription = null)
            Spacer(Modifier.width(7.dp))
            Text(if (photoSaving) "جارٍ رفع الصورة…" else "تغيير الصورة الشخصية")
        }
        Spacer(Modifier.height(14.dp))
        Text("ملفي الشخصي", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(user?.phoneNumber ?: user?.email ?: "حساب وصال", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it.take(40); feedback = "" },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("اسم الملف الشخصي") },
            placeholder = { Text("اكتب اسمك") }
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = username, onValueChange = { username = it.removePrefix("@").take(20).lowercase(); feedback = "" },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("اسم المستخدم الفريد") }, placeholder = { Text("@mahmoud") },
            supportingText = { Text("3–20 حرفاً إنجليزياً أو رقماً أو _، ويجب ألا يكون مستخدماً.") }
        )
        Button(
            onClick = {
                saving = true
                WisalMessaging.saveMyUsername(username) { ok, problem ->
                    saving = false
                    feedback = if (ok) "تم حفظ اسم المستخدم @$username." else (problem ?: "تعذر حفظ اسم المستخدم.")
                }
            },
            enabled = !saving && username.matches(Regex("^[a-z0-9_]{3,20}$")),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Navy2)
        ) { Text("حفظ اسم المستخدم", color = Color.White) }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                val clean = displayName.trim()
                if (clean.length < 2) {
                    feedback = "اكتب اسماً من حرفين على الأقل."
                } else {
                    saving = true
                    WisalMessaging.saveMyProfile(clean) { ok, problem ->
                        saving = false
                        feedback = if (ok) "تم حفظ اسم ملفك الشخصي." else (problem ?: "تعذر حفظ الملف الشخصي.")
                    }
                }
            },
            enabled = !saving && displayName.trim().length >= 2,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Gold)
        ) {
            if (saving) CircularProgressIndicator(Modifier.size(18.dp), color = Color.Black, strokeWidth = 2.dp)
            else Text("حفظ الملف الشخصي", color = Color.Black)
        }
        if (feedback.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(feedback, color = if (feedback.startsWith("تم")) Gold else Color(0xFFFFB4AB), fontSize = 12.sp)
        }
        Spacer(Modifier.height(24.dp))
        Text("ASTOH", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text("الشركة المطوّرة", color = Muted, fontSize = 11.sp)
    }
}
