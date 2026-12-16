import { AwsClient } from "aws4fetch";

const PROJECT_ID = "wisal-f7bb5";
const REGION = "us-east-005";
const S3_ENDPOINT = "https://s3.us-east-005.backblazeb2.com";
const SERVICE_NAME = "wisal-android";
const MAX_FILE_BYTES = 25 * 1024 * 1024;
const ALLOWED_PREFIXES = ["image/", "video/", "audio/"];
const ALLOWED_EXACT = new Set([
  "application/pdf", "text/plain", "application/zip",
  "application/msword",
  "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
  "application/vnd.ms-excel",
  "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
  "application/vnd.ms-powerpoint",
  "application/vnd.openxmlformats-officedocument.presentationml.presentation"
]);

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
  });
}
function b64url(value) {
  return Uint8Array.from(atob(value.replace(/-/g, "+").replace(/_/g, "/")), c => c.charCodeAt(0));
}
function decodePart(value) {
  return JSON.parse(new TextDecoder().decode(b64url(value)));
}
async function verifyFirebaseToken(request) {
  const auth = request.headers.get("Authorization") || "";
  if (!auth.startsWith("Bearer ")) throw new Error("تسجيل الدخول مطلوب.");
  const token = auth.slice(7);
  const parts = token.split(".");
  if (parts.length !== 3) throw new Error("رمز الدخول غير صالح.");
  const header = decodePart(parts[0]);
  const claims = decodePart(parts[1]);
  const now = Math.floor(Date.now() / 1000);
  if (header.alg !== "RS256" || !header.kid) throw new Error("خوارزمية رمز الدخول غير مدعومة.");
  if (claims.aud !== PROJECT_ID || claims.iss !== `https://securetoken.google.com/${PROJECT_ID}` ||
      !claims.sub || claims.sub.length > 128 || claims.exp <= now || claims.iat > now + 60) {
    throw new Error("انتهت صلاحية رمز الدخول أو لا يخص مشروع وصال.");
  }
  const keyResponse = await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");
  if (!keyResponse.ok) throw new Error("تعذر التحقق من حساب Firebase.");
  const keys = await keyResponse.json();
  const jwk = keys.keys.find(k => k.kid === header.kid);
  if (!jwk) throw new Error("مفتاح التحقق غير معروف.");
  const publicKey = await crypto.subtle.importKey("jwk", jwk, {
    name: "RSASSA-PKCS1-v1_5", hash: "SHA-256"
  }, false, ["verify"]);
  const valid = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5", publicKey, b64url(parts[2]),
    new TextEncoder().encode(parts[0] + "." + parts[1])
  );
  if (!valid) throw new Error("تعذر التحقق من هوية المستخدم.");
  return claims;
}

function base64urlBytes(bytes) {
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}
function base64urlText(value) {
  return base64urlBytes(new TextEncoder().encode(value));
}
async function contactLookupId(phone, secret) {
  if (!secret) throw new Error("ميزة جهات الاتصال لم تكتمل إعداداتها على الخادم.");
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const digest = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(phone));
  return [...new Uint8Array(digest)].map(b => b.toString(16).padStart(2, "0")).join("");
}
async function firestoreAccessToken(env) {
  if (!env.FIREBASE_SERVICE_ACCOUNT_JSON) throw new Error("لم يتم إعداد صلاحية قاعدة البيانات لخدمة جهات الاتصال.");
  const account = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT_JSON);
  const now = Math.floor(Date.now() / 1000);
  const header = base64urlText(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64urlText(JSON.stringify({
    iss: account.client_email,
    scope: "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/firebase.messaging",
    aud: "https://oauth2.googleapis.com/token",
    iat: now,
    exp: now + 3600
  }));
  const unsigned = header + "." + claim;
  const pem = account.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g, "");
  const binary = Uint8Array.from(atob(pem), ch => ch.charCodeAt(0));
  const key = await crypto.subtle.importKey("pkcs8", binary, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned));
  const assertion = unsigned + "." + base64urlBytes(new Uint8Array(signature));
  const response = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "content-type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({ grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer", assertion })
  });
  if (!response.ok) throw new Error("تعذر الاتصال بصلاحية قاعدة بيانات وصال.");
  return (await response.json()).access_token;
}
async function firestoreRequest(env, path, method = "GET", body = null) {
  const token = await firestoreAccessToken(env);
  return firestoreRequestWithToken(token, path, method, body);
}
async function firestoreRequestWithToken(token, path, method = "GET", body = null) {
  const response = await fetch("https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents/" + path, {
    method,
    headers: { authorization: "Bearer " + token, "content-type": "application/json" },
    body: body == null ? undefined : JSON.stringify(body)
  });
  if (response.status === 404) return null;
  if (!response.ok) throw new Error("تعذر الوصول إلى Firestore.");
  return response.status === 204 ? {} : await response.json();
}
async function firestoreBatchGetWithToken(token, paths) {
  if (!Array.isArray(paths) || paths.length === 0) return [];
  const response = await fetch(
    "https://firestore.googleapis.com/v1/projects/" + PROJECT_ID + "/databases/(default)/documents:batchGet",
    {
      method: "POST",
      headers: { authorization: "Bearer " + token, "content-type": "application/json" },
      body: JSON.stringify({
        documents: paths.map(path =>
          "projects/" + PROJECT_ID + "/databases/(default)/documents/" + path
        ),
        mask: { fieldPaths: ["fcmToken"] }
      })
    }
  );
  if (!response.ok) throw new Error("تعذر قراءة رموز إشعارات أعضاء المجموعة.");
  const raw = await response.text();
  try {
    const result = JSON.parse(raw);
    return Array.isArray(result) ? result : [result];
  } catch {
    // BatchGet is a streamed REST response: accept newline-delimited JSON too.
    const results = [];
    for (const line of raw.split(/\r?\n/)) {
      const value = line.trim();
      if (!value) continue;
      try { results.push(JSON.parse(value)); } catch { /* ignore an incomplete stream fragment */ }
    }
    if (results.length === 0) throw new Error("استجابة قراءة أعضاء المجموعة غير صالحة.");
    return results;
  }
}
function firestoreString(value) { return { stringValue: String(value) }; }

async function emailVerificationRequest(env, action, email, code = "") {
  if (!env.WISAL_APPS_SCRIPT_URL || !env.WISAL_API_SECRET) {
    throw new Error("خدمة التحقق بالبريد لم تُربط بعد على الخادم.");
  }
  const normalizedEmail = String(email || "").trim().toLowerCase();
  if (normalizedEmail.length > 254 || !/^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(normalizedEmail)) {
    throw new Error("يرجى إدخال بريد إلكتروني صحيح.");
  }
  const response = await fetch(env.WISAL_APPS_SCRIPT_URL, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      secret: env.WISAL_API_SECRET,
      action,
      email: normalizedEmail,
      ...(code ? { code: String(code).trim() } : {})
    }),
    redirect: "follow"
  });
  if (!response.ok) throw new Error("تعذر الاتصال بخدمة إرسال رمز التحقق.");
  let result;
  try { result = await response.json(); }
  catch { throw new Error("استجابة خدمة التحقق غير صالحة."); }
  if (result.error) throw new Error(String(result.error).slice(0, 180));
  return result;
}

async function b2NativeRequest(url, token, body = null) {
  const response = await fetch(url, {
    method: body == null ? "GET" : "POST",
    headers: {
      ...(token ? { authorization: token } : {}),
      ...(body == null ? {} : { "content-type": "application/json" })
    },
    body: body == null ? undefined : JSON.stringify(body)
  });
  const raw = await response.text();
  let data = {};
  try { data = raw ? JSON.parse(raw) : {}; } catch { data = {}; }
  if (!response.ok) {
    const code = String(data.code || "b2_request_failed");
    const message = String(data.message || "Backblaze B2 رفض الطلب.").slice(0, 220);
    const error = new Error(message);
    error.b2Code = code;
    error.b2Status = response.status;
    throw error;
  }
  return data;
}
async function b2NativeUpload(env, key, mime, bytes) {
  if (!env.B2_KEY_ID || !env.B2_APPLICATION_KEY || !env.B2_BUCKET_NAME) {
    throw new Error("إعدادات التخزين غير مكتملة على الخادم.");
  }
  const basic = btoa(env.B2_KEY_ID + ":" + env.B2_APPLICATION_KEY);
  const account = await b2NativeRequest(
    "https://api.backblazeb2.com/b2api/v4/b2_authorize_account",
    "Basic " + basic
  );
  const apiUrl = account.apiInfo?.storageApi?.apiUrl;
  const accountId = account.accountId;
  const authToken = account.authorizationToken;
  const allowed = account.allowed || {};
  if (!apiUrl || !accountId || !authToken) {
    throw new Error("استجابة تفويض Backblaze B2 غير مكتملة.");
  }
  if (!Array.isArray(allowed.capabilities) || !allowed.capabilities.includes("writeFiles")) {
    const error = new Error("مفتاح Backblaze الحالي لا يملك صلاحية writeFiles.");
    error.b2Code = "missing_writeFiles";
    error.b2Status = 401;
    throw error;
  }
  if (allowed.namePrefix && !key.startsWith(allowed.namePrefix)) {
    const error = new Error("بادئة مفتاح Backblaze لا تسمح بمسار chat-media/.");
    error.b2Code = "restricted_name_prefix";
    error.b2Status = 401;
    throw error;
  }
  let bucket = (allowed.buckets || []).find(item => item.name === env.B2_BUCKET_NAME);
  if (!bucket?.id) {
    if (!allowed.capabilities.includes("listBuckets")) {
      throw new Error("مفتاح Backblaze لا يسمح بالتحقق من حاوية التخزين. أضف صلاحية listBuckets أو اربط المفتاح بالحاوية الصحيحة.");
    }
    const listed = await b2NativeRequest(
      apiUrl + "/b2api/v4/b2_list_buckets",
      authToken,
      { accountId, bucketName: env.B2_BUCKET_NAME }
    );
    bucket = (listed.buckets || []).find(item => item.bucketName === env.B2_BUCKET_NAME);
  }
  if (!bucket?.bucketId) {
    const error = new Error("لم يعثر Backblaze على الحاوية المحددة لهذا المفتاح. تحقق من اسم wisal-media-storage ومن تقييد المفتاح.");
    error.b2Code = "bucket_not_authorized_or_missing";
    error.b2Status = 404;
    throw error;
  }

  const digest = await crypto.subtle.digest("SHA-1", bytes);
  const sha1 = [...new Uint8Array(digest)].map(byte => byte.toString(16).padStart(2, "0")).join("");
  let lastError;
  for (let attempt = 0; attempt < 5; attempt++) {
    try {
      const target = await b2NativeRequest(
        apiUrl + "/b2api/v4/b2_get_upload_url",
        authToken,
        { bucketId: bucket.bucketId }
      );
      const uploaded = await fetch(target.uploadUrl, {
        method: "POST",
        headers: {
          authorization: target.authorizationToken,
          "X-Bz-File-Name": encodeURIComponent(key),
          "Content-Type": mime,
          "X-Bz-Content-Sha1": sha1
        },
        body: bytes
      });
      const raw = await uploaded.text();
      let result = {};
      try { result = raw ? JSON.parse(raw) : {}; } catch { result = {}; }
      if (uploaded.ok) return result;
      const error = new Error(String(result.message || "فشل رفع الملف إلى Backblaze B2.").slice(0, 220));
      error.b2Code = String(result.code || "b2_upload_failed");
      error.b2Status = uploaded.status;
      lastError = error;
      if (![401, 408, 429, 500, 502, 503, 504].includes(uploaded.status)) throw error;
    } catch (error) {
      lastError = error;
      if (error.b2Status && ![401, 408, 429, 500, 502, 503, 504].includes(error.b2Status)) throw error;
    }
  }
  throw lastError || new Error("تعذر رفع الملف إلى Backblaze بعد عدة محاولات.");
}

function storageClient(env) {
  if (!env.B2_KEY_ID || !env.B2_APPLICATION_KEY || !env.B2_BUCKET_NAME) {
    throw new Error("إعدادات التخزين غير مكتملة على الخادم.");
  }
  return new AwsClient({
    accessKeyId: env.B2_KEY_ID,
    secretAccessKey: env.B2_APPLICATION_KEY,
    service: "s3",
    region: REGION
  });
}
function objectUrl(bucket, key) {
  const safeKey = key.split("/").map(encodeURIComponent).join("/");
  return new URL(`/${encodeURIComponent(bucket)}/${safeKey}`, S3_ENDPOINT);
}
function allowedMime(mime) {
  return ALLOWED_PREFIXES.some(prefix => mime.startsWith(prefix)) || ALLOWED_EXACT.has(mime);
}
function extension(name, mime) {
  const ext = (name.split(".").pop() || "").toLowerCase().replace(/[^a-z0-9]/g, "").slice(0, 10);
  if (ext) return ext;
  return mime.startsWith("image/") ? "img" : mime.startsWith("video/") ? "vid" : "bin";
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
        "Access-Control-Allow-Headers": "Authorization, Content-Type"
      }});
    }
    try {
      if (request.method === "GET" && url.pathname === "/health") return json({ status: "ok", service: SERVICE_NAME, note: "worker_only" });

      if (request.method === "POST" && url.pathname === "/v1/email/send-code") {
        const body = await request.json();
        const result = await emailVerificationRequest(env, "send", body.email);
        return json(result);
      }
      if (request.method === "POST" && url.pathname === "/v1/email/verify-code") {
        const body = await request.json();
        const result = await emailVerificationRequest(env, "verify", body.email, body.code);
        return json(result);
      }
      if (request.method === "POST" && url.pathname === "/v1/calls/notify") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const callId = String(body.callId || "");
        if (!/^[a-f0-9]{32}$/.test(callId)) return json({ error: "معرّف المكالمة غير صالح." }, 400);

        const callDoc = await firestoreRequest(env, "calls/" + callId);
        const fields = callDoc?.fields || {};
        const callerUid = fields.callerUid?.stringValue || "";
        const receiverUid = fields.receiverUid?.stringValue || "";
        const callType = fields.type?.stringValue || "audio";
        const status = fields.status?.stringValue || "";
        if (!callDoc || callerUid !== claims.sub || status !== "ringing" ||
            !receiverUid || receiverUid === callerUid || !["audio", "video"].includes(callType)) {
          return json({ error: "دعوة المكالمة غير صالحة أو لا تملك صلاحية إرسالها." }, 403);
        }

        const receiver = await firestoreRequest(env, "users/" + receiverUid);
        const receiverToken = receiver?.fields?.fcmToken?.stringValue || "";
        if (!receiverToken) return json({ error: "لم يسجل هاتف المستلم رمز الإشعارات بعد." }, 409);

        const caller = await firestoreRequest(env, "publicProfiles/" + callerUid);
        const callerName = caller?.fields?.displayName?.stringValue || "مستخدم وصال";
        const title = callType === "video" ? "مكالمة فيديو واردة" : "مكالمة صوتية واردة";
        const accessToken = await firestoreAccessToken(env);
        const sent = await fetch("https://fcm.googleapis.com/v1/projects/" + PROJECT_ID + "/messages:send", {
          method: "POST",
          headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
          body: JSON.stringify({
            message: {
              token: receiverToken,
              notification: { title, body: "يتصل بك " + callerName },
              data: {
                type: "incoming_call",
                callId,
                callerUid,
                room: fields.room?.stringValue || "",
                callType,
                title,
                body: "يتصل بك " + callerName
              },
              android: {
                priority: "HIGH",
                ttl: "120s",
                notification: { channel_id: "wisal_calls", sound: "default", visibility: "PUBLIC" }
              }
            }
          })
        });
        const result = await sent.json().catch(() => ({}));
        if (!sent.ok) {
          const detail = String(result?.error?.message || "رفض FCM إرسال الإشعار.").slice(0, 240);
          return json({ error: detail, fcmStatus: sent.status }, 502);
        }
        return json({ status: "sent", messageId: result.name || "" });
      }

      if (request.method === "POST" && url.pathname === "/v1/messages/notify") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const receiverUid = String(body.receiverUid || "");
        const chatId = String(body.chatId || "");
        const messageId = String(body.messageId || "");
        if (!receiverUid || receiverUid === claims.sub ||
            !/^[a-f0-9]{64}$/.test(chatId) || !/^[A-Za-z0-9]{20}$/.test(messageId)) {
          return json({ error: "بيانات إشعار الرسالة غير صالحة." }, 400);
        }

        const chatDoc = await firestoreRequest(env, "chats/" + chatId);
        const members = chatDoc?.fields?.members?.arrayValue?.values || [];
        const memberUids = members.map(item => item.stringValue);
        if (!memberUids.includes(claims.sub) || !memberUids.includes(receiverUid)) {
          return json({ error: "لا تملك صلاحية إرسال إشعار لهذه المحادثة." }, 403);
        }
        const messageDoc = await firestoreRequest(env, "chats/" + chatId + "/messages/" + messageId);
        if (!messageDoc || messageDoc.fields?.senderId?.stringValue !== claims.sub) {
          return json({ error: "الرسالة غير موجودة أو لا تخص حسابك." }, 403);
        }
        // Reject replayed push requests for old or future-dated messages.
        const messageCreatedAt = Number(messageDoc.fields?.createdAt?.integerValue || 0);
        if (!Number.isSafeInteger(messageCreatedAt) || messageCreatedAt <= 0 ||
            messageCreatedAt > Date.now() + 60_000 ||
            Date.now() - messageCreatedAt > 15 * 60 * 1000) {
          return json({ error: "انتهت صلاحية طلب إشعار هذه الرسالة." }, 409);
        }
        const receiver = await firestoreRequest(env, "users/" + receiverUid);
        const receiverToken = receiver?.fields?.fcmToken?.stringValue || "";
        if (!receiverToken) return json({ status: "skipped", reason: "no_receiver_token" }, 200);

        const sender = await firestoreRequest(env, "publicProfiles/" + claims.sub);
        const senderName = sender?.fields?.displayName?.stringValue || "مستخدم وصال";
        const accessToken = await firestoreAccessToken(env);
        const sent = await fetch("https://fcm.googleapis.com/v1/projects/" + PROJECT_ID + "/messages:send", {
          method: "POST",
          headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
          body: JSON.stringify({
            message: {
              token: receiverToken,
              notification: { title: senderName, body: "لديك رسالة جديدة في وصال" },
              data: {
                type: "chat_message",
                chatId,
                senderUid: claims.sub,
                title: senderName,
                body: "لديك رسالة جديدة في وصال"
              },
              android: {
                priority: "HIGH",
                notification: { channel_id: "wisal_messages", sound: "default" }
              }
            }
          })
        });
        const result = await sent.json().catch(() => ({}));
        if (!sent.ok) {
          const detail = String(result?.error?.message || "رفض FCM إرسال إشعار الرسالة.").slice(0, 240);
          return json({ error: detail, fcmStatus: sent.status }, 502);
        }
        return json({ status: "sent", messageId: result.name || "" });
      }

      if (request.method === "POST" && url.pathname === "/v1/groups/messages/notify") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const groupId = String(body.groupId || "");
        const messageId = String(body.messageId || "");
        const offset = Number(body.offset || 0);
        if (!/^[A-Za-z0-9_-]{1,128}$/.test(groupId) ||
            !/^[A-Za-z0-9]{20}$/.test(messageId) ||
            !Number.isInteger(offset) || offset < 0 || offset > 99) {
          return json({ error: "بيانات إشعار المجموعة غير صالحة." }, 400);
        }

        // Keep every invocation below the free Worker subrequest ceiling:
        // validate the sender/message, batch-read up to 30 user tokens, then send at most 30 FCM messages.
        const accessToken = await firestoreAccessToken(env);
        const groupDoc = await firestoreRequestWithToken(accessToken, "groups/" + groupId);
        const groupFields = groupDoc?.fields || {};
        const memberUids = (groupFields.members?.arrayValue?.values || [])
          .map(item => item.stringValue)
          .filter(uid => uid && /^[A-Za-z0-9_-]{1,128}$/.test(uid));
        if (!groupDoc || !memberUids.includes(claims.sub)) {
          return json({ error: "أنت لست عضواً في هذه المجموعة." }, 403);
        }

        const messageDoc = await firestoreRequestWithToken(
          accessToken, "groups/" + groupId + "/messages/" + messageId
        );
        if (!messageDoc || messageDoc.fields?.senderId?.stringValue !== claims.sub) {
          return json({ error: "الرسالة غير موجودة أو لا تخص حسابك." }, 403);
        }
        const messageCreatedAt = Number(messageDoc.fields?.createdAt?.integerValue || 0);
        if (!Number.isSafeInteger(messageCreatedAt) || messageCreatedAt <= 0 ||
            messageCreatedAt > Date.now() + 60_000 ||
            Date.now() - messageCreatedAt > 15 * 60 * 1000) {
          return json({ error: "انتهت صلاحية طلب إشعار هذه الرسالة." }, 409);
        }

        const senderDoc = await firestoreRequestWithToken(accessToken, "publicProfiles/" + claims.sub);
        const senderName = senderDoc?.fields?.displayName?.stringValue || "مستخدم وصال";
        const groupName = groupFields.name?.stringValue || "مجموعة وصال";
        const recipientUids = [...new Set(memberUids.filter(uid => uid !== claims.sub))].slice(0, 99);
        const pageUids = recipientUids.slice(offset, offset + 30);
        const nextOffset = offset + pageUids.length < recipientUids.length
          ? offset + pageUids.length
          : null;

        if (pageUids.length === 0) {
          return json({ status: "sent", sent: 0, failed: 0, nextOffset: null });
        }

        const userDocs = await firestoreBatchGetWithToken(
          accessToken, pageUids.map(uid => "users/" + uid)
        );
        const tokens = [...new Set(userDocs
          .map(item => item?.found?.fields?.fcmToken?.stringValue || "")
          .filter(Boolean))];

        const outcomes = await Promise.all(tokens.map(async token => {
          const sent = await fetch("https://fcm.googleapis.com/v1/projects/" + PROJECT_ID + "/messages:send", {
            method: "POST",
            headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
            body: JSON.stringify({
              message: {
                token,
                notification: {
                  title: senderName + " · " + groupName,
                  body: "لديك رسالة جديدة في مجموعة وصال"
                },
                data: {
                  type: "group_message",
                  groupId,
                  senderUid: claims.sub,
                  title: senderName + " · " + groupName,
                  body: "لديك رسالة جديدة في مجموعة وصال"
                },
                android: {
                  priority: "HIGH",
                  notification: { channel_id: "wisal_messages", sound: "default" }
                }
              }
            })
          });
          const result = await sent.json().catch(() => ({}));
          return { ok: sent.ok, status: sent.status, error: result?.error?.message || "" };
        }));

        const sentCount = outcomes.filter(item => item.ok).length;
        const failedCount = outcomes.length - sentCount;
        return json({
          status: tokens.length ? "processed" : "skipped",
          sent: sentCount,
          failed: failedCount,
          recipients: pageUids.length,
          nextOffset
        });
      }

      if (request.method === "POST" && url.pathname === "/v1/contacts/register") {
        const claims = await verifyFirebaseToken(request);
        const phone = String(claims.phone_number || "");
        if (!/^\+[1-9]\d{7,14}$/.test(phone)) {
          return json({ error: "يجب تسجيل الدخول برقم هاتف موثّق لتفعيل ظهور حسابك في جهات الاتصال." }, 400);
        }
        const lookupId = await contactLookupId(phone, env.CONTACT_LOOKUP_HMAC_KEY);
        const existing = await firestoreRequest(env, "phoneLookup/" + lookupId);
        const existingUid = existing?.fields?.uid?.stringValue;
        if (existingUid && existingUid !== claims.sub) {
          return json({ error: "هذا الرقم مرتبط بحساب وصال آخر. تواصل مع الدعم." }, 409);
        }
        await firestoreRequest(env, "phoneLookup/" + lookupId, "PATCH", {
          fields: { uid: firestoreString(claims.sub) }
        });
        return json({ status: "registered" });
      }
      if (request.method === "POST" && url.pathname === "/v1/contacts/match") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const phones = Array.isArray(body.phones) ? body.phones : [];
        if (phones.length > 100) return json({ error: "يمكن مطابقة 100 رقم كحد أقصى في الطلب الواحد." }, 413);
        const candidates = [...new Set(phones.map(v => String(v)))].filter(v => /^\+[1-9]\d{7,14}$/.test(v));
        const matches = [];
        for (const phone of candidates) {
          const lookupId = await contactLookupId(phone, env.CONTACT_LOOKUP_HMAC_KEY);
          const indexed = await firestoreRequest(env, "phoneLookup/" + lookupId);
          const uid = indexed?.fields?.uid?.stringValue;
          if (!uid || uid === claims.sub) continue;
          const profile = await firestoreRequest(env, "publicProfiles/" + uid);
          const fields = profile?.fields || {};
          matches.push({
            uid,
            phone,
            displayName: fields.displayName?.stringValue || "",
            photoUrl: fields.photoUrl?.stringValue || ""
          });
        }
        return json({ matches });
      }
      if (request.method === "POST" && url.pathname === "/v1/media-upload") {
        const uid = (await verifyFirebaseToken(request)).sub;
        const mime = String(request.headers.get("Content-Type") || "application/octet-stream")
          .split(";")[0].trim().toLowerCase();
        const name = String(request.headers.get("X-File-Name") || "attachment").slice(0, 120);
        const declaredSize = Number(request.headers.get("Content-Length") || 0);
        if (!allowedMime(mime)) return json({ error: "نوع الملف غير مسموح." }, 415);
        if (!Number.isFinite(declaredSize) || declaredSize <= 0 || declaredSize > MAX_FILE_BYTES) {
          return json({ error: "حجم الملف يجب ألا يتجاوز 25 ميغابايت." }, 413);
        }
        const bytes = await request.arrayBuffer();
        if (bytes.byteLength !== declaredSize || bytes.byteLength > MAX_FILE_BYTES) {
          return json({ error: "حجم الملف المرسل غير مطابق أو يتجاوز 25 ميغابايت." }, 400);
        }
        const key = `chat-media/${uid}/${crypto.randomUUID()}.${extension(name, mime)}`;
        try {
          await b2NativeUpload(env, key, mime, bytes);
        } catch (error) {
          // Expose only actionable B2 diagnostics; never return credentials or auth tokens.
          return json({
            error: error?.message || "تعذر رفع الملف إلى Backblaze.",
            storageCode: error?.b2Code || "StorageError",
            storageHttpStatus: error?.b2Status || 502
          }, 502);
        }
        return json({ mediaUrl: `${url.origin}/v1/media/${key}`, objectKey: key });
      }

      if (request.method === "POST" && url.pathname === "/v1/upload-ticket") {
        const uid = (await verifyFirebaseToken(request)).sub;
        const body = await request.json();
        const mime = String(body.mimeType || "application/octet-stream").toLowerCase();
        const name = String(body.fileName || "attachment").slice(0, 120);
        const size = Number(body.size || 0);
        if (!allowedMime(mime)) return json({ error: "نوع الملف غير مسموح." }, 415);
        if (!Number.isFinite(size) || size <= 0 || size > MAX_FILE_BYTES) {
          return json({ error: "حجم الملف يجب ألا يتجاوز 25 ميغابايت." }, 413);
        }
        const key = `chat-media/${uid}/${crypto.randomUUID()}.${extension(name, mime)}`;
        const target = objectUrl(env.B2_BUCKET_NAME, key);
        const signed = await storageClient(env).sign(target, {
          method: "PUT",
          headers: { "Content-Type": mime }
        }, { aws: { signQuery: true }, expiresIn: 300 });
        return json({
          uploadUrl: signed.url,
          mediaUrl: `${url.origin}/v1/media/${key}`,
          objectKey: key
        });
      }
      if (request.method === "GET" && url.pathname.startsWith("/v1/media/")) {
        const key = url.pathname.slice("/v1/media/".length);
        if (!key.startsWith("chat-media/") || key.includes("..")) return json({ error: "الملف غير موجود." }, 404);
        const basic = btoa(env.B2_KEY_ID + ":" + env.B2_APPLICATION_KEY);
        const account = await b2NativeRequest(
          "https://api.backblazeb2.com/b2api/v4/b2_authorize_account",
          "Basic " + basic
        );
        const allowed = account.allowed || {};
        if (!allowed.capabilities?.includes("readFiles")) {
          return json({ error: "مفتاح Backblaze الحالي لا يملك صلاحية readFiles." }, 502);
        }
        if (allowed.namePrefix && !key.startsWith(allowed.namePrefix)) {
          return json({ error: "بادئة مفتاح Backblaze لا تسمح بقراءة هذا الملف." }, 502);
        }
        const bucketAllowed = (allowed.buckets || []).some(item => item.name === env.B2_BUCKET_NAME);
        if (Array.isArray(allowed.buckets) && allowed.buckets.length > 0 && !bucketAllowed) {
          return json({ error: "مفتاح Backblaze غير مربوط بحاوية wisal-media-storage." }, 502);
        }
        const encodedKey = key.split("/").map(encodeURIComponent).join("/");
        const upstream = await fetch(
          account.apiInfo.storageApi.downloadUrl + "/file/" +
          encodeURIComponent(env.B2_BUCKET_NAME) + "/" + encodedKey,
          {
            method: "GET",
            headers: {
              authorization: account.authorizationToken,
              ...(request.headers.has("Range") ? { range: request.headers.get("Range") } : {})
            }
          }
        );
        if (!upstream.ok) {
          const detail = await upstream.text();
          let error = {};
          try { error = JSON.parse(detail); } catch { error = {}; }
          return json({
            error: String(error.message || "تعذر تنزيل الملف من Backblaze.").slice(0, 180),
            storageCode: String(error.code || "download_failed"),
            storageHttpStatus: upstream.status
          }, upstream.status === 404 ? 404 : 502);
        }
        const headers = new Headers({
          "content-type": upstream.headers.get("content-type") || "application/octet-stream",
          "cache-control": "private, no-store"
        });
        for (const name of ["content-length", "content-range", "accept-ranges", "content-disposition", "etag"]) {
          const value = upstream.headers.get(name);
          if (value) headers.set(name, value);
        }
        return new Response(upstream.body, { status: upstream.status, headers });
      }
      return json({ error: "المسار غير موجود." }, 404);
    } catch (error) {
      return json({ error: error?.message || "حدث خطأ غير متوقع." }, 400);
    }
  }
};

  if (!env.B2_KEY_ID || !env.B2_APPLICATION_KEY || !env.B2_BUCKET_NAME) {
    throw new Error("إعدادات التخزين غير مكتملة على الخادم.");
  }
  return new AwsClient({
    accessKeyId: env.B2_KEY_ID,
    secretAccessKey: env.B2_APPLICATION_KEY,
    service: "s3",
    region: REGION
  });
}
function objectUrl(bucket, key) {
  const safeKey = key.split("/").map(encodeURIComponent).join("/");
  return new URL(`/${encodeURIComponent(bucket)}/${safeKey}`, S3_ENDPOINT);
}
function allowedMime(mime) {
  return ALLOWED_PREFIXES.some(prefix => mime.startsWith(prefix)) || ALLOWED_EXACT.has(mime);
}
function extension(name, mime) {
  const ext = (name.split(".").pop() || "").toLowerCase().replace(/[^a-z0-9]/g, "").slice(0, 10);
  if (ext) return ext;
  return mime.startsWith("image/") ? "img" : mime.startsWith("video/") ? "vid" : "bin";
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: {
        "Access-Control-Allow-Origin": "*",
        "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
        "Access-Control-Allow-Headers": "Authorization, Content-Type"
      }});
    }
    try {
      if (request.method === "GET" && url.pathname === "/health") return json({ status: "ok", service: SERVICE_NAME, note: "worker_only" });

      if (request.method === "POST" && url.pathname === "/v1/email/send-code") {
        const body = await request.json();
        const result = await emailVerificationRequest(env, "send", body.email);
        return json(result);
      }
      if (request.method === "POST" && url.pathname === "/v1/email/verify-code") {
        const body = await request.json();
        const result = await emailVerificationRequest(env, "verify", body.email, body.code);
        return json(result);
      }
      if (request.method === "POST" && url.pathname === "/v1/calls/notify") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const callId = String(body.callId || "");
        if (!/^[a-f0-9]{32}$/.test(callId)) return json({ error: "معرّف المكالمة غير صالح." }, 400);

        const callDoc = await firestoreRequest(env, "calls/" + callId);
        const fields = callDoc?.fields || {};
        const callerUid = fields.callerUid?.stringValue || "";
        const receiverUid = fields.receiverUid?.stringValue || "";
        const callType = fields.type?.stringValue || "audio";
        const status = fields.status?.stringValue || "";
        if (!callDoc || callerUid !== claims.sub || status !== "ringing" ||
            !receiverUid || receiverUid === callerUid || !["audio", "video"].includes(callType)) {
          return json({ error: "دعوة المكالمة غير صالحة أو لا تملك صلاحية إرسالها." }, 403);
        }

        const receiver = await firestoreRequest(env, "users/" + receiverUid);
        const receiverToken = receiver?.fields?.fcmToken?.stringValue || "";
        if (!receiverToken) return json({ error: "لم يسجل هاتف المستلم رمز الإشعارات بعد." }, 409);

        const caller = await firestoreRequest(env, "publicProfiles/" + callerUid);
        const callerName = caller?.fields?.displayName?.stringValue || "مستخدم وصال";
        const title = callType === "video" ? "مكالمة فيديو واردة" : "مكالمة صوتية واردة";
        const accessToken = await firestoreAccessToken(env);
        const sent = await fetch("https://fcm.googleapis.com/v1/projects/" + PROJECT_ID + "/messages:send", {
          method: "POST",
          headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
          body: JSON.stringify({
            message: {
              token: receiverToken,
              notification: { title, body: "يتصل بك " + callerName },
              data: {
                type: "incoming_call",
                callId,
                callerUid,
                room: fields.room?.stringValue || "",
                callType,
                title,
                body: "يتصل بك " + callerName
              },
              android: {
                priority: "HIGH",
                ttl: "120s",
                notification: { channel_id: "wisal_calls", sound: "default", visibility: "PUBLIC" }
              }
            }
          })
        });
        const result = await sent.json().catch(() => ({}));
        if (!sent.ok) {
          const detail = String(result?.error?.message || "رفض FCM إرسال الإشعار.").slice(0, 240);
          return json({ error: detail, fcmStatus: sent.status }, 502);
        }
        return json({ status: "sent", messageId: result.name || "" });
      }

      if (request.method === "POST" && url.pathname === "/v1/messages/notify") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const receiverUid = String(body.receiverUid || "");
        const chatId = String(body.chatId || "");
        const messageId = String(body.messageId || "");
        if (!receiverUid || receiverUid === claims.sub ||
            !/^[a-f0-9]{64}$/.test(chatId) || !/^[A-Za-z0-9]{20}$/.test(messageId)) {
          return json({ error: "بيانات إشعار الرسالة غير صالحة." }, 400);
        }

        const chatDoc = await firestoreRequest(env, "chats/" + chatId);
        const members = chatDoc?.fields?.members?.arrayValue?.values || [];
        const memberUids = members.map(item => item.stringValue);
        if (!memberUids.includes(claims.sub) || !memberUids.includes(receiverUid)) {
          return json({ error: "لا تملك صلاحية إرسال إشعار لهذه المحادثة." }, 403);
        }
        const messageDoc = await firestoreRequest(env, "chats/" + chatId + "/messages/" + messageId);
        if (!messageDoc || messageDoc.fields?.senderId?.stringValue !== claims.sub) {
          return json({ error: "الرسالة غير موجودة أو لا تخص حسابك." }, 403);
        }
        // Reject replayed push requests for old or future-dated messages.
        const messageCreatedAt = Number(messageDoc.fields?.createdAt?.integerValue || 0);
        if (!Number.isSafeInteger(messageCreatedAt) || messageCreatedAt <= 0 ||
            messageCreatedAt > Date.now() + 60_000 ||
            Date.now() - messageCreatedAt > 15 * 60 * 1000) {
          return json({ error: "انتهت صلاحية طلب إشعار هذه الرسالة." }, 409);
        }
        const receiver = await firestoreRequest(env, "users/" + receiverUid);
        const receiverToken = receiver?.fields?.fcmToken?.stringValue || "";
        if (!receiverToken) return json({ status: "skipped", reason: "no_receiver_token" }, 200);

        const sender = await firestoreRequest(env, "publicProfiles/" + claims.sub);
        const senderName = sender?.fields?.displayName?.stringValue || "مستخدم وصال";
        const accessToken = await firestoreAccessToken(env);
        const sent = await fetch("https://fcm.googleapis.com/v1/projects/" + PROJECT_ID + "/messages:send", {
          method: "POST",
          headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
          body: JSON.stringify({
            message: {
              token: receiverToken,
              notification: { title: senderName, body: "لديك رسالة جديدة في وصال" },
              data: {
                type: "chat_message",
                chatId,
                senderUid: claims.sub,
                title: senderName,
                body: "لديك رسالة جديدة في وصال"
              },
              android: {
                priority: "HIGH",
                notification: { channel_id: "wisal_messages", sound: "default" }
              }
            }
          })
        });
        const result = await sent.json().catch(() => ({}));
        if (!sent.ok) {
          const detail = String(result?.error?.message || "رفض FCM إرسال إشعار الرسالة.").slice(0, 240);
          return json({ error: detail, fcmStatus: sent.status }, 502);
        }
        return json({ status: "sent", messageId: result.name || "" });
      }

      if (request.method === "POST" && url.pathname === "/v1/groups/messages/notify") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const groupId = String(body.groupId || "");
        const messageId = String(body.messageId || "");
        const offset = Number(body.offset || 0);
        if (!/^[A-Za-z0-9_-]{1,128}$/.test(groupId) ||
            !/^[A-Za-z0-9]{20}$/.test(messageId) ||
            !Number.isInteger(offset) || offset < 0 || offset > 99) {
          return json({ error: "بيانات إشعار المجموعة غير صالحة." }, 400);
        }

        // Keep every invocation below the free Worker subrequest ceiling:
        // validate the sender/message, batch-read up to 30 user tokens, then send at most 30 FCM messages.
        const accessToken = await firestoreAccessToken(env);
        const groupDoc = await firestoreRequestWithToken(accessToken, "groups/" + groupId);
        const groupFields = groupDoc?.fields || {};
        const memberUids = (groupFields.members?.arrayValue?.values || [])
          .map(item => item.stringValue)
          .filter(uid => uid && /^[A-Za-z0-9_-]{1,128}$/.test(uid));
        if (!groupDoc || !memberUids.includes(claims.sub)) {
          return json({ error: "أنت لست عضواً في هذه المجموعة." }, 403);
        }

        const messageDoc = await firestoreRequestWithToken(
          accessToken, "groups/" + groupId + "/messages/" + messageId
        );
        if (!messageDoc || messageDoc.fields?.senderId?.stringValue !== claims.sub) {
          return json({ error: "الرسالة غير موجودة أو لا تخص حسابك." }, 403);
        }
        const messageCreatedAt = Number(messageDoc.fields?.createdAt?.integerValue || 0);
        if (!Number.isSafeInteger(messageCreatedAt) || messageCreatedAt <= 0 ||
            messageCreatedAt > Date.now() + 60_000 ||
            Date.now() - messageCreatedAt > 15 * 60 * 1000) {
          return json({ error: "انتهت صلاحية طلب إشعار هذه الرسالة." }, 409);
        }

        const senderDoc = await firestoreRequestWithToken(accessToken, "publicProfiles/" + claims.sub);
        const senderName = senderDoc?.fields?.displayName?.stringValue || "مستخدم وصال";
        const groupName = groupFields.name?.stringValue || "مجموعة وصال";
        const recipientUids = [...new Set(memberUids.filter(uid => uid !== claims.sub))].slice(0, 99);
        const pageUids = recipientUids.slice(offset, offset + 30);
        const nextOffset = offset + pageUids.length < recipientUids.length
          ? offset + pageUids.length
          : null;

        if (pageUids.length === 0) {
          return json({ status: "sent", sent: 0, failed: 0, nextOffset: null });
        }

        const userDocs = await firestoreBatchGetWithToken(
          accessToken, pageUids.map(uid => "users/" + uid)
        );
        const tokens = [...new Set(userDocs
          .map(item => item?.found?.fields?.fcmToken?.stringValue || "")
          .filter(Boolean))];

        const outcomes = await Promise.all(tokens.map(async token => {
          const sent = await fetch("https://fcm.googleapis.com/v1/projects/" + PROJECT_ID + "/messages:send", {
            method: "POST",
            headers: { authorization: "Bearer " + accessToken, "content-type": "application/json" },
            body: JSON.stringify({
              message: {
                token,
                notification: {
                  title: senderName + " · " + groupName,
                  body: "لديك رسالة جديدة في مجموعة وصال"
                },
                data: {
                  type: "group_message",
                  groupId,
                  senderUid: claims.sub,
                  title: senderName + " · " + groupName,
                  body: "لديك رسالة جديدة في مجموعة وصال"
                },
                android: {
                  priority: "HIGH",
                  notification: { channel_id: "wisal_messages", sound: "default" }
                }
              }
            })
          });
          const result = await sent.json().catch(() => ({}));
          return { ok: sent.ok, status: sent.status, error: result?.error?.message || "" };
        }));

        const sentCount = outcomes.filter(item => item.ok).length;
        const failedCount = outcomes.length - sentCount;
        return json({
          status: tokens.length ? "processed" : "skipped",
          sent: sentCount,
          failed: failedCount,
          recipients: pageUids.length,
          nextOffset
        });
      }

      if (request.method === "POST" && url.pathname === "/v1/contacts/register") {
        const claims = await verifyFirebaseToken(request);
        const phone = String(claims.phone_number || "");
        if (!/^\+[1-9]\d{7,14}$/.test(phone)) {
          return json({ error: "يجب تسجيل الدخول برقم هاتف موثّق لتفعيل ظهور حسابك في جهات الاتصال." }, 400);
        }
        const lookupId = await contactLookupId(phone, env.CONTACT_LOOKUP_HMAC_KEY);
        const existing = await firestoreRequest(env, "phoneLookup/" + lookupId);
        const existingUid = existing?.fields?.uid?.stringValue;
        if (existingUid && existingUid !== claims.sub) {
          return json({ error: "هذا الرقم مرتبط بحساب وصال آخر. تواصل مع الدعم." }, 409);
        }
        await firestoreRequest(env, "phoneLookup/" + lookupId, "PATCH", {
          fields: { uid: firestoreString(claims.sub) }
        });
        return json({ status: "registered" });
      }
      if (request.method === "POST" && url.pathname === "/v1/contacts/match") {
        const claims = await verifyFirebaseToken(request);
        const body = await request.json();
        const phones = Array.isArray(body.phones) ? body.phones : [];
        if (phones.length > 100) return json({ error: "يمكن مطابقة 100 رقم كحد أقصى في الطلب الواحد." }, 413);
        const candidates = [...new Set(phones.map(v => String(v)))].filter(v => /^\+[1-9]\d{7,14}$/.test(v));
        const matches = [];
        for (const phone of candidates) {
          const lookupId = await contactLookupId(phone, env.CONTACT_LOOKUP_HMAC_KEY);
          const indexed = await firestoreRequest(env, "phoneLookup/" + lookupId);
          const uid = indexed?.fields?.uid?.stringValue;
          if (!uid || uid === claims.sub) continue;
          const profile = await firestoreRequest(env, "publicProfiles/" + uid);
          const fields = profile?.fields || {};
          matches.push({
            uid,
            phone,
            displayName: fields.displayName?.stringValue || "",
            photoUrl: fields.photoUrl?.stringValue || ""
          });
        }
        return json({ matches });
      }
      if (request.method === "POST" && url.pathname === "/v1/media-upload") {
        const uid = (await verifyFirebaseToken(request)).sub;
        const mime = String(request.headers.get("Content-Type") || "application/octet-stream")
          .split(";")[0].trim().toLowerCase();
        const name = String(request.headers.get("X-File-Name") || "attachment").slice(0, 120);
        const declaredSize = Number(request.headers.get("Content-Length") || 0);
        if (!allowedMime(mime)) return json({ error: "نوع الملف غير مسموح." }, 415);
        if (!Number.isFinite(declaredSize) || declaredSize <= 0 || declaredSize > MAX_FILE_BYTES) {
          return json({ error: "حجم الملف يجب ألا يتجاوز 25 ميغابايت." }, 413);
        }
        const bytes = await request.arrayBuffer();
        if (bytes.byteLength !== declaredSize || bytes.byteLength > MAX_FILE_BYTES) {
          return json({ error: "حجم الملف المرسل غير مطابق أو يتجاوز 25 ميغابايت." }, 400);
        }
        const key = `chat-media/${uid}/${crypto.randomUUID()}.${extension(name, mime)}`;
        const upstream = await storageClient(env).fetch(objectUrl(env.B2_BUCKET_NAME, key), {
          method: "PUT",
          headers: { "Content-Type": mime },
          body: bytes
        });
        if (!upstream.ok) {
          const xml = (await upstream.text()).slice(0, 500);
          const code = /<Code>([^<]+)<\/Code>/i.exec(xml)?.[1] || "StorageError";
          const message = /<Message>([^<]+)<\/Message>/i.exec(xml)?.[1] || "";
          const requestId = /<RequestId>([^<]+)<\/RequestId>/i.exec(xml)?.[1] || "";
          // Return only non-secret diagnostic fields; never include credentials or signed URLs.
          const hint = code === "SignatureDoesNotMatch"
            ? "رفض Backblaze توقيع طلب التخزين."
            : code === "InvalidAccessKeyId"
              ? "لم يتعرف Backblaze على معرّف مفتاح التخزين."
              : code === "NoSuchBucket"
                ? "اسم حاوية التخزين غير صحيح أو غير موجود."
                : code === "AccessDenied"
                  ? "رفض Backblaze الرفع. تحقق من صلاحية writeFiles للمفتاح، ومن تقييده بالحاوية wisal-media-storage وبادئة الملفات chat-media/."
                  : "رفض Backblaze تخزين الملف.";
          return json({
            error: hint,
            storageCode: code,
            storageHttpStatus: upstream.status,
            detail: message.slice(0, 180),
            requestId: requestId.slice(0, 100)
          }, 502);
        }
        return json({ mediaUrl: `${url.origin}/v1/media/${key}`, objectKey: key });
      }

      if (request.method === "POST" && url.pathname === "/v1/upload-ticket") {
        const uid = (await verifyFirebaseToken(request)).sub;
        const body = await request.json();
        const mime = String(body.mimeType || "application/octet-stream").toLowerCase();
        const name = String(body.fileName || "attachment").slice(0, 120);
        const size = Number(body.size || 0);
        if (!allowedMime(mime)) return json({ error: "نوع الملف غير مسموح." }, 415);
        if (!Number.isFinite(size) || size <= 0 || size > MAX_FILE_BYTES) {
          return json({ error: "حجم الملف يجب ألا يتجاوز 25 ميغابايت." }, 413);
        }
        const key = `chat-media/${uid}/${crypto.randomUUID()}.${extension(name, mime)}`;
        const target = objectUrl(env.B2_BUCKET_NAME, key);
        const signed = await storageClient(env).sign(target, {
          method: "PUT",
          headers: { "Content-Type": mime }
        }, { aws: { signQuery: true }, expiresIn: 300 });
        return json({
          uploadUrl: signed.url,
          mediaUrl: `${url.origin}/v1/media/${key}`,
          objectKey: key
        });
      }
      if (request.method === "GET" && url.pathname.startsWith("/v1/media/")) {
        const key = url.pathname.slice("/v1/media/".length);
        if (!key.startsWith("chat-media/") || key.includes("..")) return json({ error: "الملف غير موجود." }, 404);
        const signed = await storageClient(env).sign(objectUrl(env.B2_BUCKET_NAME, key), {
          method: "GET"
        }, { aws: { signQuery: true }, expiresIn: 120 });
        return Response.redirect(signed.url, 302);
      }
      return json({ error: "المسار غير موجود." }, 404);
    } catch (error) {
      return json({ error: error?.message || "حدث خطأ غير متوقع." }, 400);
    }
  }
};
