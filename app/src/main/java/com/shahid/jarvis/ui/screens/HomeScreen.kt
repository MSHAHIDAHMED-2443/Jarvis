package com.shahid.jarvis.ui.screens

import android.widget.Toast
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shahid.jarvis.data.AppSettings
import com.shahid.jarvis.data.AssistantState
import com.shahid.jarvis.service.JarvisForegroundService
import com.shahid.jarvis.service.JarvisStateHolder
import com.shahid.jarvis.ui.theme.JarvisAmber
import com.shahid.jarvis.ui.theme.JarvisBg
import com.shahid.jarvis.ui.theme.JarvisBorder
import com.shahid.jarvis.ui.theme.JarvisCyan
import com.shahid.jarvis.ui.theme.JarvisMint
import com.shahid.jarvis.ui.theme.JarvisRed
import com.shahid.jarvis.ui.theme.JarvisSurface
import com.shahid.jarvis.ui.theme.JarvisSurfaceElevated
import com.shahid.jarvis.ui.theme.JarvisText
import com.shahid.jarvis.ui.theme.JarvisTextMuted
import com.shahid.jarvis.util.PermissionUtils
import com.shahid.jarvis.widget.JarvisWidgetProvider

@Composable
fun HomeScreen(
    settings: AppSettings,
    onOpenSettings: () -> Unit,
    onOpenPermissions: () -> Unit
) {
    val context = LocalContext.current
    val uiState by JarvisStateHolder.uiState.collectAsState()
    val permStatus = PermissionUtils.checkAll(context)
    var textCommand by remember { mutableStateOf("") }

    val accent = when (uiState.assistantState) {
        AssistantState.IDLE -> JarvisCyan
        AssistantState.LISTENING -> JarvisMint
        AssistantState.THINKING, AssistantState.CONFIRMING -> JarvisAmber
        AssistantState.EXECUTING -> Color(0xFF40C4FF)
        AssistantState.SPEAKING -> Color(0xFF80F8FF)
        AssistantState.ERROR -> JarvisRed
    }

    val isActive = uiState.assistantState != AssistantState.IDLE

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisBg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "JARVIS",
                    color = JarvisCyan,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 3.sp
                )
                Text(
                    text = "Shahid ka voice assistant",
                    color = JarvisTextMuted,
                    fontSize = 12.sp
                )
            }
            Row {
                IconButton(onClick = onOpenPermissions) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = "Permissions",
                        tint = if (permStatus.allCoreGranted) JarvisMint else JarvisAmber
                    )
                }
                IconButton(onClick = onOpenSettings) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = JarvisCyan
                    )
                }
            }
        }

        // Warnings if API key or core permissions missing
        if (settings.geminiApiKey.isBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            WarningBanner(
                text = "Google AI Studio API key set nahi hai. Settings mein ja kar paste karein (simple commands phir bhi chalenge!).",
                buttonLabel = "Settings",
                onClick = onOpenSettings
            )
        }
        if (!permStatus.accessibility || !permStatus.overlay || !permStatus.microphone) {
            Spacer(modifier = Modifier.height(8.dp))
            WarningBanner(
                text = "Kuch permissions band hain (Mic / Overlay / Accessibility).",
                buttonLabel = "On Karein",
                onClick = onOpenPermissions
            )
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Animated Arc Reactor Orb
        JarvisArcOrb(
            accent = accent,
            isActive = isActive,
            onClick = {
                if (isActive) {
                    JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_STOP_CURRENT)
                } else {
                    JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_LISTEN_NOW)
                }
            }
        )

        Spacer(modifier = Modifier.height(14.dp))

        Text(
            text = uiState.assistantState.labelRomanUrdu,
            color = accent,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (uiState.assistantState == AssistantState.LISTENING && uiState.lastTranscript.isNotBlank()) {
                "\"${uiState.lastTranscript}\""
            } else {
                uiState.statusDetail.ifBlank { uiState.wakeWordStatus }
            },
            color = if (uiState.assistantState == AssistantState.ERROR) JarvisRed else JarvisTextMuted,
            fontSize = 12.sp
        )

        // Visible STOP button whenever Jarvis is doing anything
        if (isActive) {
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_STOP_CURRENT)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Rounded.Stop, contentDescription = "Stop", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Abhi Rokein (STOP)", fontWeight = FontWeight.Bold)
            }
        }

        // In-app confirmation banner when WhatsApp / Call asks for confirmation
        uiState.pendingConfirmation?.let { pending ->
            Spacer(modifier = Modifier.height(14.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisSurfaceElevated),
                border = BorderStroke(1.5.dp, JarvisAmber),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "Tasdeeq Chahiye",
                        color = JarvisAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(pending.promptRomanUrdu, color = JarvisText, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                JarvisForegroundService.sendAction(
                                    context,
                                    JarvisForegroundService.ACTION_CONFIRM_YES
                                )
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JarvisMint,
                                contentColor = Color.Black
                            )
                        ) {
                            Text("Haan (Yes)", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                JarvisForegroundService.sendAction(
                                    context,
                                    JarvisForegroundService.ACTION_CONFIRM_NO
                                )
                            },
                            modifier = Modifier.weight(1f),
                            border = BorderStroke(1.dp, JarvisRed),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = JarvisRed)
                        ) {
                            Text("Nahi (No)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Service toggle + Add Widget button row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = {
                    if (uiState.serviceRunning) {
                        JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_STOP_SERVICE)
                    } else {
                        JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_START)
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (uiState.serviceRunning) JarvisSurfaceElevated else JarvisCyan,
                    contentColor = if (uiState.serviceRunning) JarvisRed else Color(0xFF00141A)
                )
            ) {
                Text(
                    text = if (uiState.serviceRunning) "Service Band" else "Service Chalu",
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
            }

            OutlinedButton(
                onClick = {
                    val pinned = JarvisWidgetProvider.requestPin(context)
                    if (!pinned) {
                        Toast.makeText(
                            context,
                            "Home screen ko press-hold karke Widgets se 'Jarvis Mic' add karein.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, JarvisCyan),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = JarvisCyan)
            ) {
                Icon(Icons.Rounded.AddToHomeScreen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Widget Add", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Quick text command bar (testing without mic)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = textCommand,
                onValueChange = { textCommand = it },
                placeholder = { Text("Command likhein (e.g. YouTube par naat chalao)", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = JarvisCyan,
                    unfocusedBorderColor = JarvisBorder,
                    focusedTextColor = JarvisText,
                    unfocusedTextColor = JarvisText,
                    focusedContainerColor = JarvisSurface,
                    unfocusedContainerColor = JarvisSurface
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(
                onClick = {
                    val cmd = textCommand.trim()
                    if (cmd.isNotEmpty()) {
                        JarvisForegroundService.sendAction(
                            context,
                            JarvisForegroundService.ACTION_SUBMIT_TEXT,
                            cmd
                        )
                        textCommand = ""
                    }
                },
                modifier = Modifier
                    .size(50.dp)
                    .clip(CircleShape)
                    .background(JarvisCyan)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Send,
                    contentDescription = "Send command",
                    tint = Color(0xFF00141A)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Recent conversation log
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Pichli Baat-cheet",
                color = JarvisText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (uiState.history.isNotEmpty()) {
                IconButton(
                    onClick = {
                        JarvisForegroundService.sendAction(
                            context,
                            JarvisForegroundService.ACTION_CLEAR_HISTORY
                        )
                    }
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = "Clear history",
                        tint = JarvisTextMuted
                    )
                }
            }
        }

        if (uiState.history.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = JarvisSurface),
                border = BorderStroke(1.dp, JarvisBorder),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Abhi koi baat nahi hui. Mic button dabayein ya bolein 'Hey Shahid'.",
                        color = JarvisTextMuted,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Misal: \"YouTube par lo-fi music chalao\", \"7 baje ka alarm laga do\", \"Flashlight on karo\", \"Ali ko WhatsApp message bhejo\".",
                        color = JarvisCyan.copy(alpha = 0.85f),
                        fontSize = 12.sp
                    )
                }
            }
        } else {
            uiState.history.reversed().forEach { turn ->
                val isUser = turn.role == "user"
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUser) JarvisSurfaceElevated else JarvisSurface
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (isUser) JarvisBorder else JarvisCyan.copy(alpha = 0.35f)
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = if (isUser) "Shahid" else "Jarvis",
                            color = if (isUser) JarvisAmber else JarvisCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(text = turn.content, color = JarvisText, fontSize = 13.sp)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun JarvisArcOrb(
    accent: Color,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0.86f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isActive) 700 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(
        modifier = Modifier
            .size(168.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val maxR = size.minDimension / 2f
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (isActive) 0.35f else 0.16f), Color.Transparent),
                    radius = maxR * pulse
                ),
                radius = maxR * pulse
            )
            drawCircle(
                color = accent.copy(alpha = 0.55f),
                radius = maxR * 0.80f,
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                color = accent.copy(alpha = 0.85f),
                radius = maxR * 0.62f * pulse,
                style = Stroke(width = 5.dp.toPx())
            )
            drawCircle(
                color = Color(0xFF0A1826),
                radius = maxR * 0.48f
            )
        }
        Icon(
            imageVector = if (isActive) Icons.Rounded.Stop else Icons.Rounded.Mic,
            contentDescription = if (isActive) "Stop" else "Listen",
            tint = accent,
            modifier = Modifier.size(44.dp)
        )
    }
}

@Composable
private fun WarningBanner(
    text: String,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisAmber.copy(alpha = 0.12f)),
        border = BorderStroke(1.dp, JarvisAmber.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = text,
                color = JarvisAmber,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Button(
                onClick = onClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = JarvisAmber,
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text(buttonLabel, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
