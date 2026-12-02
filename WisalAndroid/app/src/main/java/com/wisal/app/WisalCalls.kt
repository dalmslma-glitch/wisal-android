package com.wisal.app

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import java.util.UUID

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
            .addOnSuccessListener { callback(call, null) }
            .addOnFailureListener { callback(null, it.localizedMessage ?: "تعذر إرسال دعوة المكالمة.") }
    }

    fun observeIncoming(onCall: (WisalCall?) -> Unit, onError: (String) -> Unit): ListenerRegistration? {
        val me = auth.currentUser?.uid ?: return null
        return db.collection("calls").whereEqualTo("receiverUid", me)
            .addSnapshotListener { snapshot, error ->
                if (error != null) { onError(error.localizedMessage ?: "تعذر استقبال دعوات الاتصال."); return@addSnapshotListener }
                val call = snapshot?.documents.orEmpty()
                    .mapNotNull { it.toObject(WisalCall::class.java)?.copy(id = it.id) }
                    .filter { it.status == "ringing" && System.currentTimeMillis() - it.createdAt < 120_000L }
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
