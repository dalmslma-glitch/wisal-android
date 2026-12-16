package com.wisal.app

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

data class WisalCall(
    val id: String = "",
    val callerUid: String = "",
    val receiverUid: String = "",
    val room: String = "",
    val type: String = "audio",
    val status: String = "ringing",
    val createdAt: Long = 0L
)

/**
 * Firestore-backed invitation/signalling for one-to-one Jitsi calls.
 * Media transport is provided by Jitsi; this class only coordinates invitations.
 */
object WisalCalls {
    private val db get() = FirebaseFirestore.getInstance()
    private val auth get() = FirebaseAuth.getInstance()
    @Volatile private var activeCallId: String? = null

    fun markActiveCall(callId: String) {
        activeCallId = callId
    }

    fun finishActiveCallOnReturn() {
        val callId = activeCallId ?: return
        activeCallId = null
        updateStatus(callId, "ended") { success, error ->
            if (!success) android.util.Log.w("WISAL_CALLS", "Unable to mark returned call as ended: ${error ?: "unknown error"}")
        }
    }

    fun create(otherUid: String, type: String, callback: (WisalCall?, String?) -> Unit) {
        val me = auth.currentUser?.uid
        if (me.isNullOrBlank()) { callback(null, "سجّل الدخول أولاً."); return }
        if (otherUid.isBlank() || otherUid == me) { callback(null, "لا يمكن الاتصال بهذا الحساب."); return }
        if (type !in listOf("audio", "video")) { callback(null, "نوع المكالمة غير صالح."); return }
        val id = UUID.randomUUID().toString().replace("-", "")
        val call = WisalCall(
            id = id, callerUid = me, receiverUid = otherUid,
            room = "wisal-call-$id", type = type, status = "ringing",
            createdAt = System.currentTimeMillis()
        )
        db.collection("calls").document(id).set(call)
            .addOnSuccessListener {
                sendIncomingCallPush(id)
                callback(call, null)
            }
            .addOnFailureListener { callback(null, it.localizedMessage ?: "تعذر إرسال دعوة المكالمة.") }
    }

    private fun sendIncomingCallPush(callId: String) {
        val user = auth.currentUser ?: return
        user.getIdToken(false).addOnSuccessListener { tokenResult ->
            val idToken = tokenResult.token ?: return@addOnSuccessListener
            Thread {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL("https://wisal-android.dalmslma.workers.dev/v1/calls/notify")
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 15000
                        doOutput = true
                        setRequestProperty("Authorization", "Bearer $idToken")
                        setRequestProperty("Content-Type", "application/json")
                    }
                    connection.outputStream.use { it.write(JSONObject().put("callId", callId).toString().toByteArray(Charsets.UTF_8)) }
                    val statusCode = connection.responseCode
                    val response = (if (statusCode in 200..299) connection.inputStream else connection.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (statusCode !in 200..299) {
                        android.util.Log.w("WISAL_CALL_PUSH", "Push request failed ($statusCode): $response")
                    } else {
                        android.util.Log.i("WISAL_CALL_PUSH", "Incoming call push accepted by server.")
                    }
                } catch (error: Exception) {
                    android.util.Log.e("WISAL_CALL_PUSH", "Unable to send call push request.", error)
                } finally {
                    connection?.disconnect()
                }
            }.start()
        }.addOnFailureListener {
            android.util.Log.e("WISAL_CALL_PUSH", "Unable to obtain Firebase ID token.", it)
        }
    }

    fun observeIncoming(onCall: (WisalCall?) -> Unit, onError: (String) -> Unit): ListenerRegistration? {
        val me = auth.currentUser?.uid ?: return null
        return db.collection("calls").whereEqualTo("receiverUid", me)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { onError(error.localizedMessage ?: "تعذر استقبال دعوات الاتصال."); return@addSnapshotListener }
                val calls = snapshot?.documents.orEmpty()
                    .mapNotNull { it.toObject(WisalCall::class.java)?.copy(id = it.id) }
                val now = System.currentTimeMillis()
                calls.filter { it.status == "ringing" && now - it.createdAt >= 120_000L }
                    .forEach { stale -> updateStatus(stale.id, "missed") }
                val call = calls
                    .filter { it.status == "ringing" && now - it.createdAt < 120_000L }
                    .maxByOrNull { it.createdAt }
                onCall(call)
            }
    }

    fun observeStatus(callId: String, onStatus: (String) -> Unit): ListenerRegistration {
        return db.collection("calls").document(callId).addSnapshotListener { snapshot, error ->
            if (error == null && snapshot != null && snapshot.exists()) {
                onStatus(snapshot.getString("status") ?: "ended")
            }
        }
    }

    fun updateStatus(callId: String, status: String, callback: (Boolean, String?) -> Unit = { _, _ -> }) {
        if (status !in listOf("accepted", "rejected", "ended", "missed")) {
            callback(false, "حالة المكالمة غير صالحة."); return
        }
        db.collection("calls").document(callId).update(
            mapOf("status" to status, "updatedAt" to System.currentTimeMillis())
        ).addOnSuccessListener { callback(true, null) }
            .addOnFailureListener { callback(false, it.localizedMessage ?: "تعذر تحديث حالة المكالمة.") }
    }
}
