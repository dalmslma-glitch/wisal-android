package com.wisal.app

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun WisalAnimatedSplash() {
    val transition = rememberInfiniteTransition(label = "wisalSplash")
    val scale by transition.animateFloat(
        initialValue = 0.97f, targetValue = 1.03f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "logoPulse"
    )
    Box(Modifier.fillMaxSize().background(Color(0xFFF2FBF5))) {
        Image(
            painter = painterResource(R.drawable.wisal_birds_wallpaper),
            contentDescription = "طيور ورسائل وزهور وصال",
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )
        Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.48f)))
        Column(
            Modifier.align(Alignment.Center).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(154.dp).scale(scale).clip(RoundedCornerShape(46.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF20C96B), Color(0xFF04713D))))
                    .border(4.dp, Color.White, RoundedCornerShape(46.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text("m", color = Color.White, fontSize = 104.sp, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic)
            }
            Spacer(Modifier.height(14.dp))
            Text("WISAL", color = Color(0xFF056B3A), fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
            Text("وصال", color = Color(0xFF14251D), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(8.dp))
            Text("أقرب إلى من تحب", color = Color(0xFF056B3A), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(20.dp))
            Text("🐦  🌸  💌", fontSize = 27.sp)
        }
        Text(
            "ASTOH",
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 18.dp),
            color = Color(0xFF056B3A), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
        )
    }
}
