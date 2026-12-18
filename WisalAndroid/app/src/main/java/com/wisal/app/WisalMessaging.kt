package com.wisal.app

import android.net.Uri
import java.util.UUID
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.security.MessageDigest
import com.google.firebase.FirebaseApp
import android.os.Handler
import android.os.Looper
import android.media.AudioManager
import android.media.ToneGenerator
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class WisalUser(
    val uid: String = "",
    val phone: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val lastSeen: Long = 0L
)
data class WisalPublicProfile(
    val uid: String = "",
    val displayName: String = "",
    val photoUrl: String = "",
    val username: String = ""
)
data class WisalBlockedUser(
    val uid: String = "",
    val displayName: String = "",
    val photoUrl: String = ""
)

data class WisalGroup(val id: String = "", val name: String = "", val createdBy: String = "", val members: List<String> = emptyList(), val admins: List<String> = emptyList(), val createdAt: Long = 0L, val lastMessage: String = "", val updatedAt: Long = 0L)
data class WisalChatPreview(
    val otherUid: String,
    val lastMessage: String,
    val time: String,
    val lastSenderId: String,
    val updatedAtMillis: Long
)

data class WisalStatus(
    val id: String = "",
    val ownerUid: String = "",
    val ownerName: String = "",
    val ownerPhotoUrl: String = "",
    val mediaUrl: String = "",
    val fileName: String = "",
    val type: String = "image",
    val createdAt: Long = 0L,
    val expiresAt: Long = 0L,
    val viewCount: Int = 0
)

data class WisalMessage(
    val id: String = "",
    val senderId: String = "",
    val text: String = "",
    val mediaUrl: String = "",
    val fileName: String = "",
    val createdAt: Long = 0L,
    val deliveredTo: List<String> = emptyList(),
    val readBy: List<String> = emptyList(),
    val type: String = "text"
)

/**
 * Cloud Firestore data layer. Chat IDs are deterministic for a pair of accounts;
 * message status is stored per recipient so sent/delivered/read are distinct states.
 */
object WisalMessaging {
    private val db get() = FirebaseFirestore.getInstance()
    private val auth get() = FirebaseAuth.getInstance()

    fun saveMyProfile(
        displayName: String = "",
        onResult: ((Boolean, String?) -> Unit)? = null
    ) {
        val user = auth.currentUser
        if (user == null) {
            onResult?.invoke(false, "لم يتم العثور على حساب مسجل الدخول.")
            return
        }
        val data = hashMapOf(
            "uid" to user.uid,
            "phone" to (user.phoneNumber ?: ""),
            "email" to (user.email ?: ""),
            "displayName" to (displayName.ifBlank { user.displayName ?: "" }),
            "photoUrl" to (user.photoUrl?.toString() ?: ""),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        db.collection("users").document(user.uid)
            .set(data, com.google.firebase.firestore.SetOptions.merge())
            .addOnSuccessListener {
                val publicProfile = mapOf(
                    "uid" to user.uid,
                    "displayName" to (displayName.ifBlank { user.displayName ?: "" }),
                    "photoUrl" to (user.photoUrl?.toString() ?: ""),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                db.collection("publicProfiles").document(user.uid)
                    .set(publicProfile, com.google.firebase.firestore.SetOptions.merge())
                    .addOnSuccessListener {
                        android.util.Log.i("WisalMessaging", "Profile saved for uid=${user.uid}")
                        onResult?.invoke(true, null)
                    }
                    .addOnFailureListener { error ->
                        val message = error.localizedMessage ?: "تعذر حفظ الملف العام للحساب."
                        android.util.Log.e("WisalMessaging", "Public profile save failed", error)
                        onResult?.invoke(false, message)
                    }
            }
            .addOnFailureListener { error ->
                val message = error.localizedMessage ?: "تعذر حفظ بيانات الحساب في Firestore."
                android.util.Log.e("WisalMessaging", "Profile save failed", error)
                onResult?.invoke(false, message)
            }
    }

    private fun ensureChatDocument(
        otherUid: String,
        onReady: () -> Unit,
        onError: (String) -> Unit
    ) {
        val me = auth.currentUser?.uid ?: run { onError("سجّل الدخول أولاً."); return }
        if (otherUid.isBlank() || otherUid == me) {
            onError("لا يمكن بدء محادثة مع هذا الحساب.")
            return
        }
        val chatRef = db.collection("chats").document(chatId(otherUid))
        // Existing conversations are read without rewriting their members array.
        // Firestore rules permit authenticated reads of a missing chat document,
        // then the client creates it with the deterministic two-member list.
        chatRef.get()
            .addOnSuccessListener { snapshot ->
                if (snapshot.exists()) {
                    val members = snapshot.get("members") as? List<*>
                    if (members != null && members.contains(me) && members.contains(otherUid)) {
                        onReady()
                    } else {
                        onError("لا تملك صلاحية فتح هذه المحادثة.")
                    }
                } else {
                    val members = listOf(me, otherUid).sorted()
                    chatRef.set(mapOf("members" to members))
                        .addOnSuccessListener { onReady() }
                        .addOnFailureListener { error ->
                            android.util.Log.e("WisalMessaging", "ensureChat create failed", error)
                            onError(error.localizedMessage ?: "تعذر إنشاء المحادثة.")
                        }
                }
            }
            .addOnFailureListener { error ->
                android.util.Log.e("WisalMessaging", "ensureChat read failed", error)
                onError(error.localizedMessage ?: "تعذر التحقق من صلاحية المحادثة.")
            }
    }

    fun ensureChat(
        otherUid: String,
        onReady: () -> Unit = {},
        onError: (String) -> Unit = {}
    ) = ensureChatDocument(otherUid, onReady, onError)

    fun chatId(otherUid: String): String {
        val ids = listOf(auth.currentUser?.uid ?: "unknown", otherUid).sorted()
        return MessageDigest.getInstance("SHA-256")
            .digest(ids.joinToString("_").toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    fun saveMyUsername(username: String, onResult: (Boolean, String?) -> Unit) {
        val user = auth.currentUser ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val clean = username.trim().removePrefix("@").lowercase(java.util.Locale.ROOT)
        if (!clean.matches(Regex("^[a-z0-9_]{3,20}$"))) {
            onResult(false, "اسم المستخدم يجب أن يكون 3–20 حرفاً إنجليزياً أو رقماً أو _.")
            return
        }
        val profileRef = db.collection("publicProfiles").document(user.uid)
        val newNameRef = db.collection("usernames").document(clean)
        db.runTransaction { transaction ->
            val profile = transaction.get(profileRef)
            val oldName = profile.getString("usernameLower").orEmpty()
            val claimed = transaction.get(newNameRef)
            val owner = claimed.getString("uid")
            if (owner != null && owner != user.uid) {
                throw IllegalStateException("اسم المستخدم مستخدم بالفعل. اختر اسماً آخر.")
            }
            if (oldName.isNotBlank() && oldName != clean) {
                val oldRef = db.collection("usernames").document(oldName)
                val oldClaim = transaction.get(oldRef)
                if (oldClaim.getString("uid") == user.uid) transaction.delete(oldRef)
            }
            transaction.set(newNameRef, mapOf("uid" to user.uid))
            transaction.set(profileRef, mapOf(
                "uid" to user.uid,
                "username" to clean,
                "usernameLower" to clean,
                "updatedAt" to FieldValue.serverTimestamp()
            ), com.google.firebase.firestore.SetOptions.merge())
            null
        }.addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { error ->
                onResult(false, error.localizedMessage ?: "تعذر حفظ اسم المستخدم.")
            }
    }

    fun searchByUsername(username: String, onResult: (List<WisalPublicProfile>, String?) -> Unit) {
        val clean = username.trim().removePrefix("@").lowercase(java.util.Locale.ROOT)
        if (!clean.matches(Regex("^[a-z0-9_]{3,20}$"))) {
            onResult(emptyList(), "اكتب اسم المستخدم كاملاً، مثل @mahmoud.")
            return
        }
        db.collection("publicProfiles").whereEqualTo("usernameLower", clean).limit(10).get()
            .addOnSuccessListener { result ->
                val myUid = auth.currentUser?.uid
                val profiles = result.documents.filter { it.id != myUid }
                    .mapNotNull { it.toObject(WisalPublicProfile::class.java)?.copy(uid = it.id) }
                onResult(profiles, if (profiles.isEmpty()) "لم نعثر على هذا الاسم. تأكد من كتابته بشكل صحيح." else null)
            }
            .addOnFailureListener { onResult(emptyList(), it.localizedMessage ?: "تعذر البحث عن اسم المستخدم.") }
    }

    fun searchPublicProfiles(name: String, onResult: (List<WisalPublicProfile>, String?) -> Unit) {
        val query = name.trim()
        if (query.length < 2) {
            onResult(emptyList(), "اكتب حرفين على الأقل للبحث عن مستخدم.")
            return
        }
        db.collection("publicProfiles")
            .orderBy("displayName")
            .startAt(query)
            .endAt(query + "\uf8ff")
            .limit(20)
            .get()
            .addOnSuccessListener { result ->
                val myUid = auth.currentUser?.uid
                val profiles = result.documents
                    .filter { it.id != myUid }
                    .mapNotNull { doc -> doc.toObject(WisalPublicProfile::class.java)?.copy(uid = doc.id) }
                onResult(profiles, if (profiles.isEmpty()) "لم نعثر على مستخدم بهذا الاسم. تأكد أن الشخص أكمل إعداد ملفه الشخصي." else null)
            }
            .addOnFailureListener { onResult(emptyList(), it.localizedMessage ?: "تعذر البحث عن المستخدمين.") }
    }

    fun observeMessages(otherUid: String, onChange: (List<WisalMessage>) -> Unit, onError: (String) -> Unit): () -> Unit {
        val myUid = auth.currentUser?.uid ?: return {}
        val ref = db.collection("chats").document(chatId(otherUid)).collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING).limitToLast(200)
        val registration = ref.addSnapshotListener { snapshot, error ->
            if (error != null) { onError(error.localizedMessage ?: "تعذر تحميل الرسائل."); return@addSnapshotListener }
            val messages = snapshot?.documents?.mapNotNull { doc ->
                doc.toObject(WisalMessage::class.java)?.copy(id = doc.id)
            }.orEmpty()
            onChange(messages)
            snapshot?.documents?.filter { doc ->
                val sender = doc.getString("senderId")
                sender != myUid && !(doc.get("deliveredTo") as? List<*>)?.contains(myUid).orFalse()
            }?.forEach { doc ->
                doc.reference.update("deliveredTo", FieldValue.arrayUnion(myUid))
            }
        }
        return { registration.remove() }
    }

    fun sendText(otherUid: String, text: String, onError: (String) -> Unit = {}, onSent: () -> Unit = {}) {
        val me = auth.currentUser?.uid ?: run { onError("سجّل الدخول أولاً."); return }
        val clean = text.trim()
        if (clean.isEmpty()) return
        val chat = db.collection("chats").document(chatId(otherUid))
        val message = hashMapOf(
            "senderId" to me,
            "text" to clean,
            "type" to "text",
            "createdAt" to System.currentTimeMillis(),
            "deliveredTo" to emptyList<String>(),
            "readBy" to listOf(me)
        )
        ensureChatDocument(otherUid, onReady = {
            chat.collection("messages").add(message)
                .addOnSuccessListener { messageRef ->
                    onSent()
                    notifyMessageReceived(otherUid, chat.id, messageRef.id)
                    chat.update(mapOf(
                        "lastMessage" to clean,
                        "lastSenderId" to me,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )).addOnFailureListener { onError(it.localizedMessage ?: "تم إرسال الرسالة لكن تعذر تحديث معاينة المحادثة.") }
                }
                .addOnFailureListener { onError(it.localizedMessage ?: "تعذر إرسال الرسالة.") }
        }, onError = onError)
    }

    private fun notifyMessageReceived(receiverUid: String, chatId: String, messageId: String) {
        val user = auth.currentUser ?: return
        user.getIdToken(false).addOnSuccessListener { tokenResult ->
            val idToken = tokenResult.token ?: return@addOnSuccessListener
            mediaExecutor.execute {
                var connection: HttpURLConnection? = null
                try {
                    val payload = JSONObject()
                        .put("receiverUid", receiverUid)
                        .put("chatId", chatId)
                        .put("messageId", messageId)
                    connection = (URL("$MEDIA_WORKER_BASE_URL/v1/messages/notify").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 20000
                        doOutput = true
                        setRequestProperty("Authorization", "Bearer $idToken")
                        setRequestProperty("Content-Type", "application/json")
                    }
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code !in 200..299) {
                        android.util.Log.w("WISAL_MESSAGE_PUSH", "Message push request failed ($code): $body")
                    }
                } catch (error: Exception) {
                    android.util.Log.e("WISAL_MESSAGE_PUSH", "Unable to request message notification.", error)
                } finally {
                    connection?.disconnect()
                }
            }
        }.addOnFailureListener {
            android.util.Log.e("WISAL_MESSAGE_PUSH", "Unable to obtain Firebase ID token.", it)
        }
    }

    private fun notifyGroupMessage(groupId: String, messageId: String) {
        val user = auth.currentUser ?: return
        user.getIdToken(false).addOnSuccessListener { tokenResult ->
            val idToken = tokenResult.token ?: return@addOnSuccessListener
            mediaExecutor.execute {
                var offset = 0
                while (true) {
                    var connection: HttpURLConnection? = null
                    try {
                        val payload = JSONObject()
                            .put("groupId", groupId)
                            .put("messageId", messageId)
                            .put("offset", offset)
                        connection = (URL("$MEDIA_WORKER_BASE_URL/v1/groups/messages/notify").openConnection() as HttpURLConnection).apply {
                            requestMethod = "POST"
                            connectTimeout = 15000
                            readTimeout = 45000
                            doOutput = true
                            setRequestProperty("Authorization", "Bearer $idToken")
                            setRequestProperty("Content-Type", "application/json")
                        }
                        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                        val code = connection.responseCode
                        val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                            ?.bufferedReader()?.use { it.readText() }.orEmpty()
                        if (code !in 200..299) {
                            android.util.Log.w("WISAL_GROUP_PUSH", "Group message push page failed ($code): $body")
                            break
                        }
                        val response = JSONObject(body)
                        val failedCount = response.optInt("failed", 0)
                        val sentCount = response.optInt("sent", 0)
                        if (failedCount > 0 || (response.optInt("recipients", 0) > 0 && sentCount == 0)) {
                            android.util.Log.w(
                                "WISAL_GROUP_PUSH",
                                "Group push page processed: sent=$sentCount failed=$failedCount"
                            )
                        }
                        if (response.isNull("nextOffset")) break
                        val nextOffset = response.optInt("nextOffset", -1)
                        if (nextOffset <= offset) {
                            android.util.Log.w("WISAL_GROUP_PUSH", "Worker returned an invalid notification page offset.")
                            break
                        }
                        offset = nextOffset
                    } catch (error: Exception) {
                        android.util.Log.e("WISAL_GROUP_PUSH", "Unable to request group message notification.", error)
                        break
                    } finally {
                        connection?.disconnect()
                    }
                }
            }
        }.addOnFailureListener {
            android.util.Log.e("WISAL_GROUP_PUSH", "Unable to obtain Firebase ID token for group notification.", it)
        }
    }

    fun submitSupportReport(category: String, message: String, onResult: (Boolean, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val cleanCategory = category.trim().take(60)
        val cleanMessage = message.trim().take(2000)
        if (cleanCategory.length < 2 || cleanMessage.length < 10) {
            onResult(false, "اكتب نوع المشكلة ووصفاً لا يقل عن 10 أحرف.")
            return
        }
        db.collection("supportReports").add(mapOf(
            "createdBy" to me,
            "category" to cleanCategory,
            "message" to cleanMessage,
            "createdAt" to FieldValue.serverTimestamp(),
            "appVersion" to "1.0",
            "platform" to "android"
        )).addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر حفظ البلاغ.") }
    }

    fun playMessageTone() {
        val context = FirebaseApp.getInstance().applicationContext
        if (!context.getSharedPreferences("wisal_settings", 0).getBoolean("message_sounds", true)) return
        runCatching {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 65)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 85)
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { tone.startTone(ToneGenerator.TONE_PROP_ACK, 95) }
                Handler(Looper.getMainLooper()).postDelayed({ runCatching { tone.release() } }, 180)
            }, 105)
        }
    }

    private const val MEDIA_WORKER_BASE_URL = "https://wisal-android.dalmslma.workers.dev"
    private val mediaExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    data class ContactMatch(val uid: String, val phone: String, val displayName: String, val photoUrl: String)

    private fun contactRequest(path: String, payload: JSONObject, callback: (JSONObject?, String?) -> Unit) {
        val user = auth.currentUser
        if (user == null) { callback(null, "سجّل الدخول أولاً."); return }
        user.getIdToken(false).addOnSuccessListener { token ->
            mediaExecutor.execute {
                try {
                    val connection = (URL("$MEDIA_WORKER_BASE_URL$path").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 20000
                        readTimeout = 30000
                        doOutput = true
                        setRequestProperty("Authorization", "Bearer ${token.token}")
                        setRequestProperty("Content-Type", "application/json")
                    }
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    connection.disconnect()
                    if (code !in 200..299) throw Exception(runCatching { JSONObject(body).optString("error") }.getOrNull()?.takeIf { it.isNotBlank() } ?: "فشل الاتصال بخدمة جهات الاتصال (HTTP $code).")
                    val result = JSONObject(body)
                    mainHandler.post { callback(result, null) }
                } catch (e: Exception) {
                    mainHandler.post { callback(null, e.localizedMessage ?: "تعذر الاتصال بخدمة جهات الاتصال.") }
                }
            }
        }.addOnFailureListener { callback(null, it.localizedMessage ?: "تعذر الحصول على رمز الحساب.") }
    }

    fun registerPhoneForContacts(onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        contactRequest("/v1/contacts/register", JSONObject()) { result, error ->
            onResult(result != null, error)
        }
    }

    fun matchContacts(e164Phones: List<String>, onResult: (List<ContactMatch>, String?) -> Unit) {
        val unique = e164Phones.distinct().filter { it.matches(Regex("^\\+[1-9]\\d{7,14}$")) }
        if (unique.isEmpty()) { onResult(emptyList(), null); return }
        val batches = unique.chunked(100)
        val all = mutableListOf<ContactMatch>()
        fun next(index: Int) {
            if (index >= batches.size) { onResult(all.distinctBy { it.uid }, null); return }
            val array = org.json.JSONArray()
            batches[index].forEach { array.put(it) }
            contactRequest("/v1/contacts/match", JSONObject().put("phones", array)) { result, error ->
                if (error != null || result == null) { onResult(all.distinctBy { it.uid }, error); return@contactRequest }
                val matches = result.optJSONArray("matches") ?: org.json.JSONArray()
                for (i in 0 until matches.length()) {
                    val item = matches.optJSONObject(i) ?: continue
                    val uid = item.optString("uid")
                    if (uid.isNotBlank()) all.add(ContactMatch(uid, item.optString("phone"), item.optString("displayName"), item.optString("photoUrl")) )
                }
                next(index + 1)
            }
        }
        next(0)
    }

    private fun uploadToB2(
        uri: Uri,
        mimeType: String,
        fileName: String,
        onResult: (String?, String?) -> Unit
    ) {
        val user = auth.currentUser
        if (user == null) { onResult(null, "سجّل الدخول أولاً."); return }
        if (MEDIA_WORKER_BASE_URL.contains("SET-YOUR")) {
            onResult(null, "لم يتم إعداد عنوان خادم تخزين وصال بعد.")
            return
        }
        user.getIdToken(false).addOnSuccessListener { token ->
            mediaExecutor.execute {
                try {
                    val context = FirebaseApp.getInstance().applicationContext
                    val fileSize = if (uri.scheme == "file") {
                        val localPath = uri.path ?: throw Exception("مسار التسجيل الصوتي غير صالح.")
                        java.io.File(localPath).length()
                    } else {
                        context.contentResolver.query(
                            uri,
                            arrayOf(android.provider.OpenableColumns.SIZE),
                            null,
                            null,
                            null
                        )?.use { cursor ->
                            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
                        } ?: -1L
                    }
                    if (fileSize <= 0L || fileSize > 25L * 1024 * 1024) {
                        throw Exception("تعذر تحديد حجم الملف أو أنه يتجاوز 25 ميغابايت.")
                    }
                    val normalizedMime = mimeType.substringBefore(";").trim().lowercase().ifBlank { "application/octet-stream" }
                    val inputStream = if (uri.scheme == "file") {
                        val localPath = uri.path ?: throw Exception("مسار التسجيل الصوتي غير صالح.")
                        java.io.File(localPath).inputStream()
                    } else {
                        context.contentResolver.openInputStream(uri)
                            ?: throw Exception("تعذر قراءة الملف المحدد.")
                    }
                    val uploadConnection = (URL("$MEDIA_WORKER_BASE_URL/v1/media-upload").openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 30000
                        readTimeout = 90000
                        doOutput = true
                        setFixedLengthStreamingMode(fileSize.toInt())
                        setRequestProperty("Authorization", "Bearer ${token.token}")
                        setRequestProperty("Content-Type", normalizedMime)
                        setRequestProperty("X-File-Name", fileName.take(120))
                    }
                    val uploadCode: Int
                    val uploadText: String
                    try {
                        inputStream.use { input ->
                            uploadConnection.outputStream.use { output ->
                                val buffer = ByteArray(64 * 1024)
                                var copied = 0L
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    copied += count
                                    if (copied > fileSize || copied > 25L * 1024 * 1024) {
                                        throw Exception("تغير حجم الملف أثناء الرفع أو تجاوز الحد المسموح.")
                                    }
                                    output.write(buffer, 0, count)
                                }
                                if (copied != fileSize) {
                                    throw Exception("لم تتم قراءة الملف كاملًا؛ أعد المحاولة.")
                                }
                            }
                        }
                        uploadCode = uploadConnection.responseCode
                        uploadText = (if (uploadCode in 200..299) uploadConnection.inputStream else uploadConnection.errorStream)
                            ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    } finally {
                        uploadConnection.disconnect()
                    }
                    if (uploadCode !in 200..299) {
                        val response = runCatching { JSONObject(uploadText) }.getOrNull()
                        val reason = response?.optString("error")?.takeIf { it.isNotBlank() }
                        val storageCode = response?.optString("storageCode").orEmpty()
                        val storageHttpStatus = response?.optInt("storageHttpStatus", 0) ?: 0
                        val storageDetail = response?.optString("detail").orEmpty().take(180)
                        val requestId = response?.optString("requestId").orEmpty().take(100)
                        android.util.Log.e(
                            "WisalMessaging",
                            "Media upload failed: workerHttp=$uploadCode, b2Http=$storageHttpStatus, storageCode=$storageCode, detail=$storageDetail, requestId=$requestId"
                        )
                        val diagnostic = buildString {
                            if (storageCode.isNotBlank()) append(" (رمز التخزين: $storageCode)")
                            if (storageDetail.isNotBlank()) append(" - $storageDetail")
                        }
                        val readiness = runCatching {
                            val check = (URL("$MEDIA_WORKER_BASE_URL/v1/media/diagnostics").openConnection() as HttpURLConnection).apply {
                                requestMethod = "GET"
                                connectTimeout = 15000
                                readTimeout = 20000
                                setRequestProperty("Authorization", "Bearer ${token.token}")
                            }
                            val checkCode = check.responseCode
                            val checkBody = (if (checkCode in 200..299) check.inputStream else check.errorStream)
                                ?.bufferedReader()?.use { it.readText() }.orEmpty()
                            check.disconnect()
                            val checkJson = JSONObject(checkBody)
                            if (checkCode !in 200..299) {
                                val reason = checkJson.optString("reason")
                                val missing = checkJson.optJSONArray("missingSecrets")
                                if (reason == "missing_storage_secrets" && missing != null) {
                                    val names = (0 until missing.length()).map { missing.optString(it) }.filter { it.isNotBlank() }
                                    "الخادم لا يرى متغيرات التخزين التالية في بيئة التشغيل: ${names.joinToString(", ")}. أضفها إلى Production Secrets في خدمة Worker النشطة."
                                } else {
                                    "تعذر فحص صلاحيات التخزين (HTTP $checkCode)${if (reason.isNotBlank()) "؛ السبب: $reason" else ""}."
                                }
                            } else {
                                val capabilities = checkJson.optJSONObject("capabilities")
                                buildList {
                                    if (!checkJson.optBoolean("bucketAuthorized")) add("مفتاح B2 غير مربوط بحاوية wisal-media-storage.")
                                    if (capabilities?.optBoolean("writeFiles") != true) add("مفتاح B2 يحتاج صلاحية writeFiles للرفع.")
                                    if (capabilities?.optBoolean("readFiles") != true) add("مفتاح B2 يحتاج صلاحية readFiles لعرض الملفات.")
                                    if (!checkJson.optBoolean("prefixAllowsMedia")) add("قيد اسم الملفات يجب أن يسمح بالبادئة chat-media/.")
                                }.takeIf { it.isNotEmpty() }?.joinToString(" ") ?: "صلاحيات B2 والحاوية والبادئة تبدو صحيحة."
                            }
                        }.getOrNull()?.let { " فحص التخزين: $it" }.orEmpty()
                        throw Exception((reason ?: "تعذر رفع الملف إلى التخزين (HTTP $uploadCode).") + diagnostic + readiness)
                    }
                    val mediaUrl = JSONObject(uploadText).optString("mediaUrl")
                    if (mediaUrl.isBlank()) throw Exception("تم رفع الملف لكن لم يصل رابط التخزين من الخادم.")
                    mainHandler.post { onResult(mediaUrl, null) }
                } catch (error: Exception) {
                    mainHandler.post { onResult(null, error.localizedMessage ?: "تعذر رفع الملف.") }
                }
            }
        }.addOnFailureListener { error ->
            onResult(null, error.localizedMessage ?: "تعذر الحصول على رمز تسجيل الدخول.")
        }
    }

    fun editDirectMessage(otherUid: String, messageId: String, newText: String, onResult: (Boolean, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val clean = newText.trim()
        if (clean.isBlank() || clean.length > 10_000) {
            onResult(false, "يجب أن يتراوح نص الرسالة بين حرف واحد و10,000 حرف.")
            return
        }
        db.collection("chats").document(chatId(otherUid)).collection("messages").document(messageId)
            .update(mapOf("text" to clean, "editedAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر تعديل الرسالة. قد تكون انتهت مهلة التعديل أو لا تملك صلاحية ذلك.") }
    }

    fun deleteDirectMessage(otherUid: String, messageId: String, onResult: (Boolean, String?) -> Unit) {
        if (auth.currentUser == null) {
            onResult(false, "سجّل الدخول أولاً.")
            return
        }
        db.collection("chats").document(chatId(otherUid)).collection("messages").document(messageId)
            .delete()
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر حذف الرسالة.") }
    }

    fun editGroupMessage(groupId: String, messageId: String, newText: String, onResult: (Boolean, String?) -> Unit) {
        if (auth.currentUser == null) {
            onResult(false, "سجّل الدخول أولاً.")
            return
        }
        val clean = newText.trim()
        if (clean.isBlank() || clean.length > 10_000) {
            onResult(false, "يجب أن يتراوح نص الرسالة بين حرف واحد و10,000 حرف.")
            return
        }
        db.collection("groups").document(groupId).collection("messages").document(messageId)
            .update(mapOf("text" to clean, "editedAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر تعديل الرسالة. قد تكون انتهت مهلة التعديل أو لا تملك صلاحية ذلك.") }
    }

    fun deleteGroupMessage(groupId: String, messageId: String, onResult: (Boolean, String?) -> Unit) {
        if (auth.currentUser == null) {
            onResult(false, "سجّل الدخول أولاً.")
            return
        }
        db.collection("groups").document(groupId).collection("messages").document(messageId)
            .delete()
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر حذف رسالة المجموعة.") }
    }

    fun createStatus(
        uri: Uri,
        mimeType: String,
        fileName: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val user = auth.currentUser ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val mime = mimeType.substringBefore(";").trim().lowercase()
        val kind = when {
            mime.startsWith("image/") -> "image"
            mime.startsWith("video/") -> "video"
            else -> { onResult(false, "اختر صورة أو فيديو لنشره كحالة."); return }
        }
        uploadToB2(uri, mime, fileName) { mediaUrl, problem ->
            if (mediaUrl.isNullOrBlank()) {
                onResult(false, problem ?: "تعذر رفع الحالة.")
                return@uploadToB2
            }
            val now = System.currentTimeMillis()
            db.collection("statuses").add(mapOf(
                "ownerUid" to user.uid,
                "ownerName" to (user.displayName ?: user.email ?: "مستخدم وصال"),
                "ownerPhotoUrl" to (user.photoUrl?.toString() ?: ""),
                "mediaUrl" to mediaUrl,
                "fileName" to fileName.take(120),
                "type" to kind,
                "createdAt" to now,
                "expiresAt" to now + 24L * 60L * 60L * 1000L
            )).addOnSuccessListener { onResult(true, null) }
                .addOnFailureListener { onResult(false, it.localizedMessage ?: "تم رفع الملف لكن تعذر نشر الحالة في وصال.") }
        }
    }

    fun observeStatuses(
        onChange: (List<WisalStatus>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        if (auth.currentUser == null) return {}
        val myUid = auth.currentUser?.uid.orEmpty()
        val snapshotVersion = java.util.concurrent.atomic.AtomicLong(0L)
        val registration = db.collection("statuses")
            .whereGreaterThan("expiresAt", System.currentTimeMillis() + 30_000L)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage ?: "تعذر تحميل الحالات.")
                    return@addSnapshotListener
                }
                val version = snapshotVersion.incrementAndGet()
                val active = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.toObject(WisalStatus::class.java)?.copy(id = doc.id)
                }.sortedByDescending { it.createdAt }
                val myStatuses = active.filter { it.ownerUid == myUid }
                if (myStatuses.isEmpty()) {
                    onChange(active)
                    return@addSnapshotListener
                }

                // Publish the list immediately, then publish all view counts together.
                // Updating one status at a time with the original list caused later
                // callbacks to reset counts that had already been loaded for other statuses.
                onChange(active)
                val pending = java.util.concurrent.atomic.AtomicInteger(myStatuses.size)
                val viewCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
                fun finishCountLoad() {
                    if (pending.decrementAndGet() == 0 && snapshotVersion.get() == version) {
                        onChange(active.map { status ->
                            status.copy(viewCount = viewCounts[status.id] ?: status.viewCount)
                        })
                    }
                }
                myStatuses.forEach { status ->
                    db.collection("statuses").document(status.id).collection("views").get()
                        .addOnSuccessListener { views ->
                            viewCounts[status.id] = views.size()
                            finishCountLoad()
                        }
                        .addOnFailureListener { finishCountLoad() }
                }
            }
        return { registration.remove() }
    }

    fun markStatusViewed(statusId: String, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val viewRef = db.collection("statuses").document(statusId).collection("views").document(me)
        viewRef.get().addOnSuccessListener { existing ->
            if (existing.exists()) {
                onResult(true, null)
            } else {
                viewRef.set(mapOf("uid" to me, "viewedAt" to FieldValue.serverTimestamp()))
                    .addOnSuccessListener { onResult(true, null) }
                    .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر تسجيل مشاهدة الحالة.") }
            }
        }.addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر التحقق من مشاهدة الحالة.") }
    }

    fun sendImage(otherUid: String, uri: Uri, onError: (String) -> Unit = {}, onComplete: () -> Unit = {}) {
        sendAttachment(otherUid, uri, "image/jpeg", "image.jpg", onError, onComplete)
    }

    fun sendAttachment(
        otherUid: String,
        uri: Uri,
        mimeType: String,
        fileName: String,
        onError: (String) -> Unit = {},
        onComplete: () -> Unit = {}
    ) {
        val me = auth.currentUser?.uid ?: run { onError("سجّل الدخول أولاً."); onComplete(); return }
        val conversationId = chatId(otherUid)
        val chat = db.collection("chats").document(conversationId)
        val safeName = fileName.ifBlank { "attachment" }.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        val kind = when {
            mimeType.startsWith("image/") -> "image"
            mimeType.startsWith("video/") -> "video"
            mimeType.startsWith("audio/") -> "audio"
            else -> "file"
        }
        val preview = when (kind) {
            "image" -> "📷 صورة"
            "video" -> "🎬 فيديو"
            "audio" -> "🎵 مقطع صوتي"
            else -> "📎 $fileName"
        }
        ensureChatDocument(otherUid, onReady = {
            uploadToB2(uri, mimeType, safeName) { mediaUrl, problem ->
                if (mediaUrl == null) {
                    onError(problem ?: "تعذر رفع المرفق.")
                    onComplete()
                    return@uploadToB2
                }
                chat.collection("messages").add(hashMapOf(
                    "senderId" to me, "text" to preview, "mediaUrl" to mediaUrl,
                    "fileName" to fileName, "type" to kind,
                    "createdAt" to System.currentTimeMillis(),
                    "deliveredTo" to emptyList<String>(), "readBy" to listOf(me)
                )).addOnSuccessListener { messageRef ->
                    // Media messages use the same authenticated push path as text messages.
                    notifyMessageReceived(otherUid, chat.id, messageRef.id)
                    chat.update(mapOf(
                        "lastMessage" to preview,
                        "lastSenderId" to me,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )).addOnFailureListener { onError(it.localizedMessage ?: "تم إرسال المرفق لكن تعذر تحديث معاينة المحادثة.") }
                }.addOnFailureListener { onError(it.localizedMessage ?: "تعذر إرسال المرفق.") }
                    .addOnCompleteListener { onComplete() }
            }
        }, onError = {
            onError(it)
            onComplete()
        })
    }


    fun updateMyPhoto(
        uri: Uri,
        mimeType: String,
        fileName: String,
        displayName: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val user = auth.currentUser ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        uploadToB2(uri, mimeType, fileName) { mediaUrl, problem ->
            if (mediaUrl.isNullOrBlank()) {
                onResult(false, problem ?: "تعذر رفع الصورة.")
                return@uploadToB2
            }
            val name = displayName.trim().ifBlank { user.displayName.orEmpty() }
            val privateData = mapOf(
                "uid" to user.uid,
                "displayName" to name,
                "photoUrl" to mediaUrl,
                "phone" to (user.phoneNumber ?: ""),
                "email" to (user.email ?: ""),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val publicData = mapOf(
                "uid" to user.uid,
                "displayName" to name,
                "photoUrl" to mediaUrl,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val batch = db.batch()
            batch.set(db.collection("users").document(user.uid), privateData, com.google.firebase.firestore.SetOptions.merge())
            batch.set(db.collection("publicProfiles").document(user.uid), publicData, com.google.firebase.firestore.SetOptions.merge())
            batch.commit().addOnSuccessListener {
                val profile = com.google.firebase.auth.UserProfileChangeRequest.Builder()
                    .setPhotoUri(Uri.parse(mediaUrl)).setDisplayName(name).build()
                user.updateProfile(profile).addOnCompleteListener {
                    // Firestore remains the source of the public profile; Auth refresh is best-effort.
                    onResult(true, mediaUrl)
                }
            }.addOnFailureListener {
                onResult(false, it.localizedMessage ?: "تم رفع الصورة لكن تعذر حفظ بيانات الملف الشخصي.")
            }
        }
    }


    fun blockUser(
        otherUid: String,
        displayName: String,
        photoUrl: String = "",
        onResult: (Boolean, String?) -> Unit
    ) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        if (otherUid.isBlank() || otherUid == me) {
            onResult(false, "لا يمكنك حظر هذا الحساب.")
            return
        }
        db.collection("users").document(me).collection("blockedUsers").document(otherUid)
            .set(mapOf(
                "uid" to otherUid,
                "displayName" to displayName.trim().take(40),
                "photoUrl" to photoUrl.take(1000),
                "blockedAt" to FieldValue.serverTimestamp()
            ))
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر حظر المستخدم. تحقق من نشر قواعد الخصوصية المحدّثة.") }
    }

    fun unblockUser(otherUid: String, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        if (otherUid.isBlank() || otherUid == me) {
            onResult(false, "الحساب المطلوب غير صالح.")
            return
        }
        db.collection("users").document(me).collection("blockedUsers").document(otherUid)
            .delete()
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر إلغاء الحظر.") }
    }

    fun observeBlockedUsers(
        onChange: (List<WisalBlockedUser>) -> Unit,
        onError: (String) -> Unit
    ): () -> Unit {
        val me = auth.currentUser?.uid ?: return {}
        val registration = db.collection("users").document(me).collection("blockedUsers")
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error.localizedMessage ?: "تعذر تحميل قائمة المستخدمين المحظورين.")
                    return@addSnapshotListener
                }
                onChange(snapshot?.documents.orEmpty().map { doc ->
                    WisalBlockedUser(
                        uid = doc.id,
                        displayName = doc.getString("displayName").orEmpty(),
                        photoUrl = doc.getString("photoUrl").orEmpty()
                    )
                }.sortedBy { it.displayName.lowercase() })
            }
        return { registration.remove() }
    }

    fun observeBlockStatus(otherUid: String, onChange: (Boolean) -> Unit, onError: (String) -> Unit = {}): () -> Unit {
        val me = auth.currentUser?.uid ?: return {}
        if (otherUid.isBlank() || otherUid == me) return {}
        val registration = db.collection("users").document(me).collection("blockedUsers")
            .document(otherUid)
            .addSnapshotListener { snapshot, error ->
                if (error != null) onError(error.localizedMessage ?: "تعذر التحقق من حالة الحظر.")
                else onChange(snapshot?.exists() == true)
            }
        return { registration.remove() }
    }

    fun createGroup(name: String, onResult: (WisalGroup?, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(null, "سجّل الدخول أولاً."); return }
        val cleanName = name.trim().take(60)
        if (cleanName.length < 2) { onResult(null, "اسم المجموعة يجب أن يتكون من حرفين على الأقل."); return }
        val ref = db.collection("groups").document()
        val group = WisalGroup(
            id = ref.id, name = cleanName, createdBy = me,
            members = listOf(me), admins = listOf(me), createdAt = System.currentTimeMillis(),
            lastMessage = "تم إنشاء المجموعة", updatedAt = System.currentTimeMillis()
        )
        ref.set(group).addOnSuccessListener { onResult(group, null) }
            .addOnFailureListener { onResult(null, it.localizedMessage ?: "تعذر إنشاء المجموعة. تحقق من نشر قواعد Firestore الجديدة.") }
    }

    fun observeMyGroups(onChange: (List<WisalGroup>) -> Unit, onError: (String) -> Unit): () -> Unit {
        val me = auth.currentUser?.uid ?: return {}
        val registration = db.collection("groups").whereArrayContains("members", me)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { onError(error.localizedMessage ?: "تعذر تحميل المجموعات."); return@addSnapshotListener }
                val groups = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(WisalGroup::class.java)?.copy(id = doc.id)
                }.orEmpty().sortedByDescending { it.updatedAt.takeIf { value -> value > 0L } ?: it.createdAt }
                onChange(groups)
            }
        return { registration.remove() }
    }


    fun addGroupMember(groupId: String, memberUid: String, onResult: (Boolean, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val target = memberUid.trim()
        if (target.isBlank() || target == me) { onResult(false, "أدخل معرّف حساب عضو آخر."); return }
        db.collection("groups").document(groupId).get().addOnSuccessListener { snap ->
            if (!snap.exists()) { onResult(false, "المجموعة غير موجودة."); return@addOnSuccessListener }
            val admins = snap.get("admins") as? List<String> ?: listOf(snap.getString("createdBy").orEmpty())
            if (snap.getString("createdBy") != me && me !in admins) { onResult(false, "مشرفو المجموعة فقط يستطيعون إضافة الأعضاء."); return@addOnSuccessListener }
            val members = snap.get("members") as? List<String> ?: emptyList()
            if (target in members) { onResult(false, "هذا الحساب عضو بالفعل."); return@addOnSuccessListener }
            if (members.size >= 100) { onResult(false, "وصلت المجموعة إلى الحد الأقصى للأعضاء."); return@addOnSuccessListener }
            db.collection("groups").document(groupId).update("members", members + target)
                .addOnSuccessListener { onResult(true, null) }
                .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذرت إضافة العضو. انشر قواعد Firestore المحدّثة.") }
        }.addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر قراءة المجموعة.") }
    }

    fun removeGroupMember(groupId: String, memberUid: String, onResult: (Boolean, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val target = memberUid.trim()
        if (target.isBlank() || target == me) {
            onResult(false, "لا يمكنك إزالة نفسك بهذا الإجراء. استخدم مغادرة المجموعة.")
            return
        }
        val ref = db.collection("groups").document(groupId)
        db.runTransaction { transaction ->
            val snapshot = transaction.get(ref)
            if (!snapshot.exists()) throw IllegalStateException("المجموعة غير موجودة.")
            val creator = snapshot.getString("createdBy").orEmpty()
            val members = (snapshot.get("members") as? List<String> ?: emptyList()).toMutableList()
            val admins = (snapshot.get("admins") as? List<String> ?: listOf(creator)).toMutableList()
            if (me != creator && me !in admins) {
                throw IllegalStateException("مشرفو المجموعة فقط يستطيعون إزالة الأعضاء.")
            }
            if (me != creator && target in admins) {
                throw IllegalStateException("منشئ المجموعة فقط يستطيع إزالة مشرف آخر.")
            }
            if (target == creator) throw IllegalStateException("لا يمكن إزالة منشئ المجموعة.")
            if (target !in members) throw IllegalStateException("هذا الحساب ليس عضواً في المجموعة.")
            members.remove(target)
            admins.remove(target)
            transaction.update(ref, mapOf("members" to members, "admins" to admins))
            null
        }.addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذرت إزالة العضو.") }
    }

    fun leaveGroup(groupId: String, onResult: (Boolean, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val ref = db.collection("groups").document(groupId)
        db.runTransaction { transaction ->
            val snapshot = transaction.get(ref)
            if (!snapshot.exists()) throw IllegalStateException("المجموعة غير موجودة.")
            val creator = snapshot.getString("createdBy").orEmpty()
            if (creator == me) {
                throw IllegalStateException("منشئ المجموعة لا يمكنه المغادرة قبل نقل ملكية المجموعة.")
            }
            val members = (snapshot.get("members") as? List<String> ?: emptyList()).toMutableList()
            val admins = (snapshot.get("admins") as? List<String> ?: listOf(creator)).toMutableList()
            if (!members.remove(me)) throw IllegalStateException("أنت لست عضواً في هذه المجموعة.")
            admins.remove(me)
            transaction.update(ref, mapOf("members" to members, "admins" to admins))
            null
        }.addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذرت مغادرة المجموعة.") }
    }

    fun getOrCreateGroupCallRoom(groupId: String, onResult: (String?, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(null, "سجّل الدخول أولاً."); return }
        val ref = db.collection("groups").document(groupId)
        db.runTransaction { transaction ->
            val snapshot = transaction.get(ref)
            val members = snapshot.get("members") as? List<String> ?: emptyList()
            if (!snapshot.exists() || me !in members) {
                throw IllegalStateException("هذه المكالمة متاحة لأعضاء المجموعة فقط.")
            }
            val existingRoom = snapshot.getString("activeCallRoom")
            val startedAt = snapshot.getTimestamp("activeCallStartedAt")?.toDate()?.time ?: 0L
            val now = System.currentTimeMillis()
            if (!existingRoom.isNullOrBlank() && startedAt > now - 4 * 60 * 60 * 1000L) {
                existingRoom
            } else {
                val newRoom = "wisal-${UUID.randomUUID().toString().replace("-", "")}"
                transaction.update(ref, mapOf(
                    "activeCallRoom" to newRoom,
                    "activeCallStartedAt" to com.google.firebase.Timestamp.now()
                ))
                newRoom
            }
        }.addOnSuccessListener { room -> onResult(room, null) }
            .addOnFailureListener { error ->
                onResult(null, error.localizedMessage ?: "تعذر إنشاء غرفة المكالمة الجماعية.")
            }
    }

    fun setGroupAdmin(groupId: String, memberUid: String, makeAdmin: Boolean, onResult: (Boolean, String?) -> Unit) {
        val me = auth.currentUser?.uid ?: run { onResult(false, "سجّل الدخول أولاً."); return }
        val ref = db.collection("groups").document(groupId)
        ref.get().addOnSuccessListener { snapshot ->
            if (!snapshot.exists()) { onResult(false, "المجموعة غير موجودة."); return@addOnSuccessListener }
            if (snapshot.getString("createdBy") != me) { onResult(false, "منشئ المجموعة فقط يستطيع تعيين المشرفين."); return@addOnSuccessListener }
            val members = snapshot.get("members") as? List<String> ?: emptyList()
            if (memberUid !in members || memberUid == me) { onResult(false, "اختر عضواً آخر من المجموعة."); return@addOnSuccessListener }
            val admins = (snapshot.get("admins") as? List<String> ?: listOf(me)).toMutableSet()
            if (makeAdmin) admins.add(memberUid) else admins.remove(memberUid)
            admins.add(me)
            ref.update("admins", admins.toList()).addOnSuccessListener { onResult(true, null) }
                .addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر تحديث صلاحيات المشرف.") }
        }.addOnFailureListener { onResult(false, it.localizedMessage ?: "تعذر قراءة المجموعة.") }
    }

    fun sendGroupText(groupId: String, text: String, onError: (String) -> Unit = {}, onSent: () -> Unit = {}) {
        val me = auth.currentUser?.uid ?: run { onError("سجّل الدخول أولاً."); return }
        val clean = text.trim()
        if (clean.isEmpty()) return
        val group = db.collection("groups").document(groupId)
        group.collection("messages").add(hashMapOf(
            "senderId" to me, "text" to clean, "type" to "text",
            "createdAt" to System.currentTimeMillis(),
            "deliveredTo" to emptyList<String>(), "readBy" to listOf(me)
        )).addOnSuccessListener { messageRef ->
            onSent()
            notifyGroupMessage(groupId, messageRef.id)
            group.update(mapOf("lastMessage" to clean, "updatedAt" to System.currentTimeMillis()))
        }.addOnFailureListener { onError(it.localizedMessage ?: "تعذر إرسال رسالة المجموعة.") }
    }

    fun sendGroupAttachment(
        groupId: String,
        uri: Uri,
        mimeType: String,
        fileName: String,
        onError: (String) -> Unit = {},
        onComplete: () -> Unit = {}
    ) {
        val me = auth.currentUser?.uid ?: run { onError("سجّل الدخول أولاً."); onComplete(); return }
        val group = db.collection("groups").document(groupId)
        val safeName = fileName.ifBlank { "attachment" }.replace(Regex("[^A-Za-z0-9._-]"), "_").take(100)
        val kind = when {
            mimeType.startsWith("image/") -> "image"
            mimeType.startsWith("video/") -> "video"
            mimeType.startsWith("audio/") -> "audio"
            else -> "file"
        }
        val preview = when (kind) {
            "image" -> "📷 صورة"
            "video" -> "🎬 فيديو"
            "audio" -> "🎵 مقطع صوتي"
            else -> "📎 $fileName"
        }
        group.get().addOnSuccessListener { snapshot ->
            val members = snapshot.get("members") as? List<*> ?: emptyList<Any>()
            if (!snapshot.exists() || me !in members) {
                onError("أنت لست عضواً في هذه المجموعة.")
                onComplete()
                return@addOnSuccessListener
            }
            uploadToB2(uri, mimeType, safeName) { mediaUrl, problem ->
                if (mediaUrl == null) {
                    onError(problem ?: "تعذر رفع مرفق المجموعة.")
                    onComplete()
                    return@uploadToB2
                }
                group.collection("messages").add(hashMapOf(
                    "senderId" to me, "text" to preview, "mediaUrl" to mediaUrl,
                    "fileName" to fileName, "type" to kind,
                    "createdAt" to System.currentTimeMillis(),
                    "deliveredTo" to emptyList<String>(), "readBy" to listOf(me)
                )).addOnSuccessListener { messageRef ->
                    notifyGroupMessage(groupId, messageRef.id)
                    group.update(mapOf("lastMessage" to preview, "updatedAt" to System.currentTimeMillis()))
                }.addOnFailureListener { onError(it.localizedMessage ?: "تعذر إرسال مرفق المجموعة.") }
                    .addOnCompleteListener { onComplete() }
            }
        }.addOnFailureListener {
            onError(it.localizedMessage ?: "تعذر التحقق من عضوية المجموعة.")
            onComplete()
        }
    }

    fun observeGroupMessages(groupId: String, onChange: (List<WisalMessage>) -> Unit, onError: (String) -> Unit): () -> Unit {
        val me = auth.currentUser?.uid ?: return {}
        val registration = db.collection("groups").document(groupId).collection("messages")
            .orderBy("createdAt", Query.Direction.ASCENDING).limitToLast(200)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { onError(error.localizedMessage ?: "تعذر تحميل رسائل المجموعة."); return@addSnapshotListener }
                val documents = snapshot?.documents.orEmpty()
                onChange(documents.mapNotNull { doc -> doc.toObject(WisalMessage::class.java)?.copy(id = doc.id) })
                documents.filter { doc ->
                    doc.getString("senderId") != me &&
                        !(doc.get("deliveredTo") as? List<*>)?.contains(me).orFalse()
                }.forEach { doc ->
                    doc.reference.update("deliveredTo", FieldValue.arrayUnion(me))
                }
            }
        return { registration.remove() }
    }

    fun markRead(otherUid: String) {
        val context = FirebaseApp.getInstance().applicationContext
        if (!context.getSharedPreferences("wisal_settings", 0).getBoolean("read_receipts", true)) return
        val me = auth.currentUser?.uid ?: return
        db.collection("chats").document(chatId(otherUid)).collection("messages")
            .whereNotEqualTo("senderId", me).get().addOnSuccessListener { result ->
                result.documents.forEach { doc ->
                    doc.reference.update("readBy", FieldValue.arrayUnion(me))
                }
            }
    }

    fun markGroupRead(groupId: String) {
        val context = FirebaseApp.getInstance().applicationContext
        if (!context.getSharedPreferences("wisal_settings", 0).getBoolean("read_receipts", true)) return
        val me = auth.currentUser?.uid ?: return
        db.collection("groups").document(groupId).collection("messages")
            .whereNotEqualTo("senderId", me).get().addOnSuccessListener { result ->
                result.documents.forEach { doc ->
                    doc.reference.update("readBy", FieldValue.arrayUnion(me))
                }
            }
    }

    fun setTyping(otherUid: String, isTyping: Boolean) {
        val me = auth.currentUser?.uid ?: return
        db.collection("chats").document(chatId(otherUid)).collection("typing").document(me)
            .set(mapOf("isTyping" to isTyping, "updatedAt" to FieldValue.serverTimestamp()))
    }

    fun observeTyping(otherUid: String, onChange: (Boolean) -> Unit): () -> Unit {
        val other = otherUid
        val me = auth.currentUser?.uid ?: return {}
        val registration = db.collection("chats").document(chatId(otherUid)).collection("typing").document(other)
            .addSnapshotListener { snapshot, error ->
                if (error == null) onChange(snapshot?.getBoolean("isTyping") == true)
            }
        return { registration.remove() }
    }

    fun observeMyChatPreviews(onChange: (List<WisalChatPreview>) -> Unit, onError: (String) -> Unit): () -> Unit {
        val me = auth.currentUser?.uid ?: return {}
        val registration = db.collection("chats").whereArrayContains("members", me)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { onError(error.localizedMessage ?: "تعذر تحميل المحادثات."); return@addSnapshotListener }
                val previews = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    val members = doc.get("members") as? List<*> ?: return@mapNotNull null
                    val other = members.filterIsInstance<String>().firstOrNull { it != me } ?: return@mapNotNull null
                    val timestamp = doc.getTimestamp("updatedAt")?.toDate()?.time
                        ?: doc.getLong("updatedAt") ?: 0L
                    val time = if (timestamp > 0L) {
                        java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(timestamp))
                    } else ""
                    WisalChatPreview(
                        otherUid = other,
                        lastMessage = doc.getString("lastMessage").orEmpty(),
                        time = time,
                        lastSenderId = doc.getString("lastSenderId").orEmpty(),
                        updatedAtMillis = timestamp
                    )
                }.sortedByDescending { it.updatedAtMillis }
                onChange(previews)
            }
        return { registration.remove() }
    }

    fun observeMyChats(onChange: (List<String>) -> Unit, onError: (String) -> Unit): () -> Unit =
        observeMyChatPreviews({ previews -> onChange(previews.map { it.otherUid }) }, onError)

    private fun Boolean?.orFalse() = this ?: false
}
