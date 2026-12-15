package com.wisal.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.FirebaseNetworkException

private val WisalGreen = Color(0xFF078B48)
private val WisalDeepGreen = Color(0xFF056B3A)
private val WisalMint = Color(0xFFE9F8EE)
private val WisalInk = Color(0xFF14251D)
private val WisalMuted = Color(0xFF66776D)

@Composable
fun WisalAuthScreen(onSignedIn: () -> Unit) {
    EmailAuthScreen(onSignedIn = onSignedIn)
}

@Composable
private fun EmailAuthScreen(onSignedIn: () -> Unit) {
    val auth = remember { FirebaseAuth.getInstance() }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var displayName by remember { mutableStateOf("") }
    var createAccount by remember { mutableStateOf(true) }
    var showPassword by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var messageIsSuccess by remember { mutableStateOf(false) }
    var showForm by remember { mutableStateOf(false) }

    MaterialTheme(colorScheme = lightColorScheme(primary = WisalGreen, background = Color.White, surface = Color.White, onSurface = WisalInk)) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).background(
                        Brush.verticalGradient(listOf(Color(0xFFE8F8EE), Color.White, Color(0xFFF4FBF6)))
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.fillMaxWidth().height(if (showForm) 210.dp else 330.dp)) {
                        Image(
                            painter = painterResource(R.drawable.wisal_birds_wallpaper),
                            contentDescription = "طيور ورسائل وصال",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.22f)))
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                Modifier.size(if (showForm) 92.dp else 116.dp).clip(RoundedCornerShape(34.dp))
                                    .background(Brush.linearGradient(listOf(Color(0xFF19B85D), WisalDeepGreen)))
                                    .border(3.dp, Color.White, RoundedCornerShape(34.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("m", color = Color.White, fontSize = if (showForm) 57.sp else 74.sp, fontWeight = FontWeight.Black, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
                            }
                            Spacer(Modifier.height(7.dp))
                            Text("WISAL", color = WisalDeepGreen, fontSize = 29.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                            Text("وصال", color = WisalInk, fontSize = 27.sp, fontWeight = FontWeight.ExtraBold)
                            Text("أقرب إلى من تحب", color = WisalDeepGreen, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    if (!showForm) {
                        Spacer(Modifier.height(8.dp))
                        Text("مرحباً بك في وصال", color = WisalInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("تواصل بسهولة مع أصدقائك وعائلتك", color = WisalMuted, fontSize = 13.sp)
                        Spacer(Modifier.height(20.dp))
                        Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Button(
                                onClick = { createAccount = true; showForm = true; message = "" },
                                modifier = Modifier.fillMaxWidth().height(56.dp),
                                shape = RoundedCornerShape(28.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = WisalGreen)
                            ) { Icon(Icons.Default.Person, null); Spacer(Modifier.width(8.dp)); Text("إنشاء حساب جديد", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                            OutlinedButton(
                                onClick = { createAccount = false; showForm = true; message = "" },
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                shape = RoundedCornerShape(28.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = WisalDeepGreen)
                            ) { Text("تسجيل الدخول", fontWeight = FontWeight.Bold, fontSize = 16.sp) }
                        }
                        Spacer(Modifier.height(15.dp))
                        Text("أو", color = WisalMuted, fontSize = 12.sp)
                        Spacer(Modifier.height(10.dp))
                        Surface(color = Color.White, shape = RoundedCornerShape(24.dp), shadowElevation = 3.dp, modifier = Modifier.fillMaxWidth().padding(horizontal = 26.dp).clickable { showForm = true; createAccount = false; message = "" }) {
                            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                                Icon(Icons.Default.Email, null, tint = WisalGreen)
                                Spacer(Modifier.width(8.dp))
                                Text("المتابعة بالبريد الإلكتروني", color = WisalInk, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Surface(
                            color = Color.White,
                            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 0.dp, bottomEnd = 0.dp),
                            shadowElevation = 7.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(Modifier.padding(horizontal = 22.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (createAccount) "أنشئ حسابك الجديد" else "مرحباً بعودتك", color = WisalInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.height(5.dp))
                                Text(if (createAccount) "ابدأ التواصل مع أصدقائك وعائلتك" else "سجّل الدخول للمتابعة إلى وصال", color = WisalMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                                Spacer(Modifier.height(18.dp))
                                if (createAccount) {
                                    OutlinedTextField(
                                        value = displayName, onValueChange = { displayName = it.take(40) },
                                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                                        label = { Text("الاسم الكامل") },
                                        leadingIcon = { Icon(Icons.Default.Person, null, tint = WisalGreen) },
                                        colors = wisalAuthFieldColors()
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                OutlinedTextField(
                                    value = email, onValueChange = { email = it.trim() },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("البريد الإلكتروني") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                    leadingIcon = { Icon(Icons.Default.Email, null, tint = WisalGreen) },
                                    colors = wisalAuthFieldColors()
                                )
                                Spacer(Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = password, onValueChange = { password = it },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("كلمة المرور (6 أحرف على الأقل)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    leadingIcon = { Icon(Icons.Default.Lock, null, tint = WisalGreen) },
                                    trailingIcon = { TextButton(onClick = { showPassword = !showPassword }) { Text(if (showPassword) "إخفاء" else "إظهار", color = WisalGreen) } },
                                    colors = wisalAuthFieldColors()
                                )
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = {
                                        message = ""
                                        if (!email.contains("@")) message = "أدخل بريداً إلكترونياً صحيحاً."
                                        else if (password.length < 6) message = "كلمة المرور يجب ألا تقل عن 6 أحرف."
                                        else if (createAccount && displayName.isBlank()) message = "اكتب اسمك للمتابعة."
                                        else {
                                            busy = true
                                            val task = if (createAccount) auth.createUserWithEmailAndPassword(email, password)
                                                       else auth.signInWithEmailAndPassword(email, password)
                                            task.addOnCompleteListener { result ->
                                                busy = false
                                                if (result.isSuccessful) {
                                                    val user = auth.currentUser
                                                    if (user == null) {
                                                        messageIsSuccess = false
                                                        message = "تعذر قراءة بيانات الحساب بعد تسجيل الدخول. حاول مرة أخرى."
                                                    } else if (createAccount) {
                                                        val profile = com.google.firebase.auth.userProfileChangeRequest { this.displayName = displayName.trim() }
                                                        user.updateProfile(profile).addOnCompleteListener { profileResult ->
                                                            if (!profileResult.isSuccessful) {
                                                                busy = false
                                                                messageIsSuccess = false
                                                                message = "تم إنشاء الحساب، لكن تعذر حفظ الاسم. حاول تسجيل الدخول مجدداً."
                                                                auth.signOut()
                                                            } else {
                                                                user.sendEmailVerification().addOnCompleteListener { verificationResult ->
                                                                    busy = false
                                                                    auth.signOut()
                                                                    messageIsSuccess = verificationResult.isSuccessful
                                                                    message = if (verificationResult.isSuccessful) {
                                                                        "تم إنشاء الحساب وإرسال رابط التحقق إلى بريدك. افتح الرابط ثم سجّل الدخول."
                                                                    } else {
                                                                        "تم إنشاء الحساب، لكن تعذر إرسال رسالة التحقق. سجّل الدخول لاحقاً لإعادة المحاولة."
                                                                    }
                                                                }
                                                            }
                                                        }
                                                    } else if (!user.isEmailVerified) {
                                                        user.sendEmailVerification().addOnCompleteListener { verificationResult ->
                                                            busy = false
                                                            auth.signOut()
                                                            messageIsSuccess = verificationResult.isSuccessful
                                                            message = if (verificationResult.isSuccessful) {
                                                                "بريدك لم يُتحقق منه بعد. أرسلنا رابط التحقق مرة أخرى؛ افتحه ثم سجّل الدخول."
                                                            } else {
                                                                "يجب التحقق من بريدك قبل استخدام وصال، وتعذر إرسال الرابط الآن. حاول لاحقاً."
                                                            }
                                                        }
                                                    } else {
                                                        busy = false
                                                        onSignedIn()
                                                    }
                                                } else {
                                                    busy = false
                                                    messageIsSuccess = false
                                                    message = wisalAuthError(result.exception, createAccount)
                                                }
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(54.dp),
                                    enabled = !busy,
                                    shape = RoundedCornerShape(18.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = WisalGreen, contentColor = Color.White)
                                ) {
                                    if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                                    else Text(if (createAccount) "إنشاء الحساب" else "تسجيل الدخول", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                                if (!createAccount) {
                                    TextButton(
                                        onClick = {
                                            val cleanEmail = email.trim()
                                            if (!cleanEmail.contains("@")) {
                                                messageIsSuccess = false
                                                message = "اكتب بريدك الإلكتروني أولاً لإرسال رابط إعادة التعيين."
                                            } else {
                                                busy = true
                                                message = ""
                                                auth.sendPasswordResetEmail(cleanEmail)
                                                    .addOnCompleteListener { result ->
                                                        busy = false
                                                        messageIsSuccess = result.isSuccessful
                                                        message = if (result.isSuccessful) {
                                                            "إذا كان البريد مسجلاً، فسيصلك رابط إعادة تعيين كلمة المرور. تحقق أيضاً من مجلد الرسائل غير المرغوب فيها."
                                                        } else {
                                                            wisalAuthError(result.exception, false)
                                                        }
                                                    }
                                            }
                                        },
                                        enabled = !busy && email.contains("@")
                                    ) {
                                        Text("نسيت كلمة المرور؟", color = WisalGreen, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                TextButton(onClick = { createAccount = !createAccount; message = ""; messageIsSuccess = false }) {
                                    Text(if (createAccount) "لديك حساب؟ تسجيل الدخول" else "ليس لديك حساب؟ إنشاء حساب", color = WisalGreen, fontWeight = FontWeight.SemiBold)
                                }
                                if (message.isNotBlank()) {
                                    Text(message, color = if (messageIsSuccess) WisalDeepGreen else Color(0xFFB3261E), textAlign = TextAlign.Center, fontSize = 12.sp)
                                }
                                TextButton(onClick = { showForm = false; message = "" }) { Text("العودة إلى شاشة الترحيب", color = WisalMuted) }
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    Surface(color = WisalMint, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp)) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Text("☎", color = WisalGreen, fontSize = 16.sp)
                            Spacer(Modifier.width(7.dp))
                            Text("التسجيل برقم الهاتف سيتوفر قريباً", color = WisalDeepGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                    Text("رسائلك وصورك ولحظاتك في مكان واحد", color = WisalDeepGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(7.dp))
                    Text("ASTOH", color = WisalGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(22.dp))
                }
            }
        }
    }
}

@Composable
private fun wisalAuthFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = WisalInk,
    unfocusedTextColor = WisalInk,
    focusedBorderColor = WisalGreen,
    unfocusedBorderColor = Color(0xFFD8E7DD),
    focusedLabelColor = WisalGreen,
    cursorColor = WisalGreen,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White
)

private fun wisalAuthError(error: Exception?, creating: Boolean): String {
    return when (error) {
        is FirebaseAuthUserCollisionException ->
            "هذا البريد الإلكتروني مستخدم بالفعل. سجّل الدخول إلى حسابك بدلاً من إنشاء حساب جديد."
        is FirebaseAuthWeakPasswordException ->
            "كلمة المرور ضعيفة. استخدم 6 أحرف على الأقل."
        is FirebaseAuthInvalidCredentialsException ->
            "البريد الإلكتروني أو كلمة المرور غير صحيحة. تحقق من البيانات وحاول مجدداً."
        is FirebaseAuthInvalidUserException ->
            "لا يوجد حساب بهذا البريد. يمكنك إنشاء حساب جديد."
        is FirebaseNetworkException ->
            "تعذر الاتصال بالإنترنت. تحقق من اتصالك ثم حاول مرة أخرى."
        else -> if (creating) "تعذر إنشاء الحساب حالياً. تحقق من البيانات وحاول مجدداً."
                else "تعذر تسجيل الدخول. تحقق من البريد الإلكتروني وكلمة المرور."
    }
}
