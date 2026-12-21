package com.wisal.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.PeerConnection
import java.net.HttpURLConnection
import java.net.URL

/**
 * Firestore signaling for native one-to-one WebRTC calls.
 * SDP is stored on the call document; ICE candidates use a participant-only subcollection.
 */
object WisalCallSignaling {
    private val db get() = FirebaseFirestore.getInstance()
    private val main = Handler(Looper.getMainLooper())

    fun publishDescription(callId: String, field: String, sdp: String, callback: (Boolean, String?) -> Unit) {
        if (field !in listOf("offerSdp", "answerSdp") || sdp.isBlank() || sdp.length > 200_000) {
            callback(false, "بيانات الاتصال غير صالحة."); return
        }
        db.collection("calls").document(callId).update(
            mapOf(field to sdp, "${field.removeSuffix("Sdp")}Type" to field.removeSuffix("Sdp").lowercase(), "updatedAt" to System.currentTimeMillis())
        ).addOnSuccessListener { callback(true, null) }
            .addOnFailureListener { callback(false, it.localizedMessage ?: "تعذر حفظ بيانات الاتصال.") }
    }

    fun addCandidate(callId: String, candidate: String, sdpMid: String?, sdpMLineIndex: Int, callback: (Boolean) -> Unit = {}) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: run { callback(false); return }
        if (candidate.isBlank() || candidate.length > 4096 || sdpMLineIndex !in 0..32) { callback(false); return }
        db.collection("calls").document(callId).collection("candidates").add(
            mapOf(
                "senderUid" to uid,
                "candidate" to candidate,
                "sdpMid" to (sdpMid ?: "0"),
                "sdpMLineIndex" to sdpMLineIndex,
                "createdAt" to System.currentTimeMillis()
            )
        ).addOnSuccessListener { callback(true) }
            .addOnFailureListener { callback(false) }
    }

    fun observeCall(callId: String, callback: (Map<String, Any>?) -> Unit): ListenerRegistration =
        db.collection("calls").document(callId).addSnapshotListener { snapshot, error ->
            if (error == null && snapshot != null && snapshot.exists()) callback(snapshot.data)
        }

    fun observeRemoteCandidates(callId: String, localUid: String, callback: (String, String?, Int) -> Unit): ListenerRegistration =
        db.collection("calls").document(callId).collection("candidates")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                snapshot.documentChanges.forEach { change ->
                    if (change.type.name == "ADDED") {
                        val data = change.document.data
                        val sender = data["senderUid"] as? String ?: return@forEach
                        if (sender == localUid) return@forEach
                        val candidate = data["candidate"] as? String ?: return@forEach
                        val mid = data["sdpMid"] as? String
                        val index = (data["sdpMLineIndex"] as? Number)?.toInt() ?: 0
                        callback(candidate, mid, index)
                    }
                }
            }

    fun loadIceServers(context: Context, callback: (List<PeerConnection.IceServer>, Boolean) -> Unit) {
        val fallback = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()
        )
        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) { callback(fallback, false); return }
        user.getIdToken(false).addOnSuccessListener { result ->
            val token = result.token
            if (token.isNullOrBlank()) { callback(fallback, false); return@addOnSuccessListener }
            Thread {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL("https://wisal-android.dalmslma.workers.dev/v1/calls/ice-config")
                        .openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8000
                        readTimeout = 8000
                        setRequestProperty("Authorization", "Bearer $token")
                    }
                    if (connection.responseCode !in 200..299) {
                        main.post { callback(fallback, false) }
                        return@Thread
                    }
                    val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                    val array = json.optJSONArray("iceServers") ?: JSONArray()
                    val servers = mutableListOf<PeerConnection.IceServer>()
                    for (i in 0 until array.length()) {
                        val item = array.optJSONObject(i) ?: continue
                        val urlsValue = item.opt("urls")
                        val urls = when (urlsValue) {
                            is String -> listOf(urlsValue)
                            is JSONArray -> (0 until urlsValue.length()).mapNotNull { urlsValue.optString(it).takeIf(String::isNotBlank) }
                            else -> emptyList()
                        }
                        urls.forEach { url ->
                            val builder = PeerConnection.IceServer.builder(url)
                            item.optString("username").takeIf(String::isNotBlank)?.let(builder::setUsername)
                            item.optString("credential").takeIf(String::isNotBlank)?.let(builder::setPassword)
                            servers.add(builder.createIceServer())
                        }
                    }
                    val usable = servers.ifEmpty { fallback }
                    val turnAvailable = usable.any { server -> server.urls.any { url -> url.startsWith("turn:", true) || url.startsWith("turns:", true) } }
                    main.post { callback(usable, turnAvailable) }
                } catch (_: Exception) {
                    main.post { callback(fallback, false) }
                } finally {
                    connection?.disconnect()
                }
            }.start()
        }.addOnFailureListener { callback(fallback, false) }
    }
}
