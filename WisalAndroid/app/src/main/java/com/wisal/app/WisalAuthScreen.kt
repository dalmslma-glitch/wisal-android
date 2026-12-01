package com.wisal.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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

    MaterialTheme(colorScheme = lightColorScheme(primary = WisalGreen, background = Color.White, surface = Color.White, onSurface = WisalInk)) {
        CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Rtl) {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).background(
                        Brush.verticalGradient(listOf(Color(0xFFE7F8ED), Color.White, Color(0xFFF4FBF6)))
                    ).padding(horizontal = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(28.dp))
                    Box(Modifier.fillMaxWidth().height(205.dp), contentAlignment = Alignment.Center) {
                        Text("✉", modifier = Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 18.dp), fontSize = 32.sp, color = Color(0xFF70B98A))
                        Text("✿", modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 20.dp), fontSize = 34.sp, color = Color(0xFFEF9BB1))
                        Text("✉", modifier = Modifier.align(Alignment.TopEnd).padding(end = 22.dp, top = 34.dp), fontSize = 28.sp, color = Color(0xFF86B9E9))
                        Text("🌸", modifier = Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 14.dp), fontSize = 30.sp)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(112.dp).clip(RoundedCornerShape(34.dp))
                                    .background(Brush.linearGradient(listOf(Color(0xFF18B85D), WisalDeepGreen)))
                                    .border(3.dp, Color.White, RoundedCornerShape(34.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("W", color = Color.White, fontSize = 66.sp, fontWeight = FontWeight.Black)
                            }
                            Spacer(Modifier.height(5.dp))
                            Text("WISAL", color = WisalDeepGreen, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                        }
                        Text("🐦", modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 0.dp), fontSize = 24.sp)
                    }
                    Text("وصال", color = WisalInk, fontSize = 29.sp, fontWeight = FontWeight.ExtraBold)
                    Text("تواصل أقرب إلى من تحب", color = WisalMuted, fontSize = 14.sp)
                    Spacer(Modifier.height(18.dp))
                    Surface(
                        color = Color.White,
                        shape = RoundedCornerShape(28.dp),
                        shadowElevation = 8.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(horizontal = 20.dp, vertical = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(if (createAccount) "أنشئ حسابك الجديد" else "مرحباً بعودتك", color = WisalInk, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            Text(if (createAccount) "ابدأ التواصل مع أصدقائك وعائلتك" else "سجّل الدخول للمتابعة إلى وصال", color = WisalMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(18.dp))
                            if (createAccount) {
                                OutlinedTextField(
                                    value = displayName, onValueChange = { displayName = it },
                                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                                    label = { Text("الاسم") },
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
                                                if (createAccount && user != null) {
                                                    val profile = com.google.firebase.auth.userProfileChangeRequest { this.displayName = displayName.trim() }
                                                    user.updateProfile(profile).addOnCompleteListener { onSignedIn() }
                                                } else onSignedIn()
                                            } else message = wisalAuthError(result.exception, createAccount)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(54.dp),
                                enabled = !busy,
                                shape = RoundedCornerShape(18.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = WisalGreen, contentColor = Color.White)
                            ) {
                                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                                else Text(if (createAccount) "إنشاء حساب جديد" else "تسجيل الدخول", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                            TextButton(onClick = { createAccount = !createAccount; message = "" }) {
                                Text(if (createAccount) "لديك حساب؟ تسجيل الدخول" else "ليس لديك حساب؟ إنشاء حساب", color = WisalGreen, fontWeight = FontWeight.SemiBold)
                            }
                            if (message.isNotBlank()) Text(message, color = Color(0xFFB3261E), textAlign = TextAlign.Center, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    Text("🌿  رسائلك وصورك ولحظاتك في مكان واحد  🌿", color = WisalDeepGreen, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        color = WisalMint,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text("☎", color = WisalGreen, fontSize = 16.sp)
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "التسجيل برقم الهاتف سيتوفر قريباً",
                                color = WisalDeepGreen,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    Spacer(Modifier.height(7.dp))
                    Text("يمكنك التسجيل الآن بالبريد الإلكتروني أو تسجيل الدخول إلى حسابك الحالي.", color = WisalMuted, fontSize = 11.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(22.dp))
                    Text("ASTOH", color = WisalGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(18.dp))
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
