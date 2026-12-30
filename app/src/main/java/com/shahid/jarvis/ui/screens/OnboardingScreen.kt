package com.shahid.jarvis.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.shahid.jarvis.ui.theme.JarvisAmber
import com.shahid.jarvis.ui.theme.JarvisBg
import com.shahid.jarvis.ui.theme.JarvisBorder
import com.shahid.jarvis.ui.theme.JarvisCyan
import com.shahid.jarvis.ui.theme.JarvisMint
import com.shahid.jarvis.ui.theme.JarvisSurface
import com.shahid.jarvis.ui.theme.JarvisText
import com.shahid.jarvis.ui.theme.JarvisTextMuted
import com.shahid.jarvis.util.PermissionUtils

@Composable
fun OnboardingScreen(
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf(PermissionUtils.checkAll(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = PermissionUtils.checkAll(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        status = PermissionUtils.checkAll(context)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisBg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Assalam-o-Alaikum, Shahid!",
            color = JarvisCyan,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Jarvis ko phone par poora control dene ke liye ye permissions on karein. Aap ka audio phone se bahar nahi jaata jab tak 'Hey Shahid' na suna jaye.",
            color = JarvisTextMuted,
            fontSize = 14.sp,
            lineHeight = 20.sp
        )

        Spacer(modifier = Modifier.height(18.dp))

        PermissionCard(
            icon = Icons.Rounded.Mic,
            title = "Microphone",
            description = "Awaaz sunne aur 'Hey Shahid' wake word pakadne ke liye.",
            granted = status.microphone,
            actionLabel = "Allow Karein",
            onAction = { runtimePermLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
        )

        PermissionCard(
            icon = Icons.Rounded.Layers,
            title = "Display Over Other Apps",
            description = "Har app aur home screen ke upar Jarvis ka floating button dikhane ke liye.",
            granted = status.overlay,
            actionLabel = "On Karein",
            onAction = { PermissionUtils.openOverlaySettings(context) }
        )

        PermissionCard(
            icon = Icons.Rounded.AccessibilityNew,
            title = "Accessibility Service",
            description = "WhatsApp message bhejne, YouTube play karne, screen parhne aur tap/scroll ke liye.",
            granted = status.accessibility,
            actionLabel = "Settings Kholein",
            onAction = { PermissionUtils.openAccessibilitySettings(context) }
        )

        PermissionCard(
            icon = Icons.Rounded.Contacts,
            title = "Contacts",
            description = "Naam bol kar call karne aur WhatsApp contact dhoondhne ke liye.",
            granted = status.contacts,
            actionLabel = "Allow Karein",
            onAction = { runtimePermLauncher.launch(arrayOf(Manifest.permission.READ_CONTACTS)) }
        )

        PermissionCard(
            icon = Icons.Rounded.Call,
            title = "Phone",
            description = "Aapki tasdeeq (confirmation) ke baad seedha call lagane ke liye.",
            granted = status.phone,
            actionLabel = "Allow Karein",
            onAction = { runtimePermLauncher.launch(arrayOf(Manifest.permission.CALL_PHONE)) }
        )

        PermissionCard(
            icon = Icons.Rounded.Notifications,
            title = "Notifications",
            description = "Always-on Jarvis service aur quick Stop button dikhane ke liye.",
            granted = status.notifications,
            actionLabel = "Allow Karein",
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runtimePermLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                }
            }
        )

        PermissionCard(
            icon = Icons.Rounded.BatteryChargingFull,
            title = "Battery Optimization Band Karein",
            description = "Taake phone background mein Jarvis ko band na kare aur wake word chalta rahe.",
            granted = status.batteryUnrestricted,
            actionLabel = "Unrestricted Karein",
            onAction = { PermissionUtils.openBatteryOptimizationSettings(context) }
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedButton(
            onClick = {
                val perms = mutableListOf(
                    Manifest.permission.RECORD_AUDIO,
                    Manifest.permission.READ_CONTACTS,
                    Manifest.permission.CALL_PHONE
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    perms.add(Manifest.permission.POST_NOTIFICATIONS)
                }
                runtimePermLauncher.launch(perms.toTypedArray())
            },
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, JarvisCyan),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = JarvisCyan)
        ) {
            Text("Ek Saath Runtime Permissions Maangein")
        }

        Spacer(modifier = Modifier.height(10.dp))

        Button(
            onClick = onContinue,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = JarvisCyan,
                contentColor = Color(0xFF00141A)
            )
        ) {
            Text(
                text = if (status.allCoreGranted) "Jarvis Shuru Karein" else "Abhi Aage Badhein",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }

        if (!status.allCoreGranted) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Baqi permissions baad mein bhi Home screen se 'Permissions' daba kar on kar sakte hain.",
                color = JarvisAmber,
                fontSize = 12.sp
            )
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = JarvisSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (granted) JarvisMint.copy(alpha = 0.55f) else JarvisBorder
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = title,
                tint = if (granted) JarvisMint else JarvisCyan,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = JarvisText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = description,
                    color = JarvisTextMuted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (granted) {
                Text(
                    text = "ON",
                    color = JarvisMint,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = JarvisCyan.copy(alpha = 0.16f),
                        contentColor = JarvisCyan
                    )
                ) {
                    Text(actionLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
