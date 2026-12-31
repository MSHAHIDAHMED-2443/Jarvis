package com.shahid.jarvis.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shahid.jarvis.ai.GeminiClient
import com.shahid.jarvis.data.AppSettings
import com.shahid.jarvis.data.SpeechLanguageOption
import com.shahid.jarvis.data.WakeWordEngineType
import com.shahid.jarvis.service.JarvisForegroundService
import com.shahid.jarvis.ui.theme.JarvisAmber
import com.shahid.jarvis.ui.theme.JarvisBg
import com.shahid.jarvis.ui.theme.JarvisBorder
import com.shahid.jarvis.ui.theme.JarvisCyan
import com.shahid.jarvis.ui.theme.JarvisMint
import com.shahid.jarvis.ui.theme.JarvisRed
import com.shahid.jarvis.ui.theme.JarvisSurface
import com.shahid.jarvis.ui.theme.JarvisText
import com.shahid.jarvis.ui.theme.JarvisTextMuted
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onSave: (AppSettings) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val geminiClient = remember { GeminiClient() }

    var apiKey by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var modelName by remember(settings.modelName) { mutableStateOf(settings.modelName) }
    var speechLang by remember(settings.speechLanguageTag) { mutableStateOf(settings.speechLanguageTag) }
    var confirmations by remember(settings.confirmationsEnabled) { mutableStateOf(settings.confirmationsEnabled) }
    var autoStart by remember(settings.autoStartService) { mutableStateOf(settings.autoStartService) }
    var wakeEngine by remember(settings.wakeWordEngine) { mutableStateOf(settings.wakeWordEngine) }
    var picovoiceKey by remember(settings.picovoiceAccessKey) { mutableStateOf(settings.picovoiceAccessKey) }
    var picovoicePpnPath by remember(settings.picovoiceKeywordPath) { mutableStateOf(settings.picovoiceKeywordPath) }
    var voskPath by remember(settings.voskModelPath) { mutableStateOf(settings.voskModelPath) }

    var testingKey by remember { mutableStateOf(false) }
    var testResultOk by remember { mutableStateOf<Boolean?>(null) }
    var testResultMessage by remember { mutableStateOf("") }

    val ppnPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val dest = File(context.filesDir, "hey_shahid.ppn")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
                picovoicePpnPath = dest.absolutePath
                Toast.makeText(context, ".ppn file save ho gayi!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, "File copy fail: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = JarvisCyan,
        unfocusedBorderColor = JarvisBorder,
        focusedTextColor = JarvisText,
        unfocusedTextColor = JarvisText,
        focusedContainerColor = JarvisBg,
        unfocusedContainerColor = JarvisBg
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisBg)
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = JarvisCyan)
            }
            Text(
                text = "Jarvis Settings",
                color = JarvisCyan,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Google Gemini API Section
        SettingsSection(title = "Google Gemini API (EncryptedStorage)") {
            Text(
                text = "aistudio.google.com se apni Google AI Studio API Key yahan paste karein. Ye EncryptedSharedPreferences mein safe rehti hai.",
                color = JarvisTextMuted,
                fontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = apiKey,
                onValueChange = {
                    apiKey = it
                    testResultOk = null
                    testResultMessage = ""
                },
                label = { Text("Google AI Studio API Key") },
                singleLine = true,
                visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showApiKey = !showApiKey }) {
                        Icon(
                            imageVector = if (showApiKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "Toggle visibility",
                            tint = JarvisCyan
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Test Key button showing success or exact API error
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        testingKey = true
                        testResultOk = null
                        testResultMessage = ""
                        scope.launch {
                            val res = geminiClient.testApiKey(apiKey, modelName)
                            testingKey = false
                            res.fold(
                                onSuccess = { okMsg ->
                                    testResultOk = true
                                    testResultMessage = okMsg
                                },
                                onFailure = { err ->
                                    testResultOk = false
                                    testResultMessage = err.message ?: "Unknown error"
                                }
                            )
                        }
                    },
                    enabled = !testingKey,
                    border = BorderStroke(1.dp, JarvisCyan),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = JarvisCyan)
                ) {
                    if (testingKey) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = JarvisCyan
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Check ho raha hai...")
                    } else {
                        Text("Test Key", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (testResultOk != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (testResultOk == true) JarvisMint.copy(alpha = 0.12f)
                        else JarvisRed.copy(alpha = 0.12f)
                    ),
                    border = BorderStroke(
                        1.dp,
                        if (testResultOk == true) JarvisMint else JarvisRed
                    ),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (testResultOk == true) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (testResultOk == true) JarvisMint else JarvisRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = testResultMessage,
                            color = if (testResultOk == true) JarvisMint else JarvisRed,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            Text("Gemini Model (Default: gemini-3.5-flash-lite):", color = JarvisText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            AppSettings.PRESET_MODELS.forEach { preset ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { modelName = preset }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = modelName == preset,
                        onClick = { modelName = preset },
                        colors = RadioButtonDefaults.colors(selectedColor = JarvisCyan)
                    )
                    Text(preset, color = JarvisText, fontSize = 13.sp)
                }
            }
            OutlinedTextField(
                value = modelName,
                onValueChange = { modelName = it },
                label = { Text("Custom Gemini model naam likhein") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = fieldColors
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Thinking level: MINIMAL • Streaming SSE • Structured JSON • Live Google Search grounding sirf zaroorat par.",
                color = JarvisTextMuted,
                fontSize = 11.sp
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Speech & Safety Section
        SettingsSection(title = "Boli aur Safety") {
            Text("Speech Recognition Language:", color = JarvisText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            SpeechLanguageOption.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { speechLang = option.tag }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = speechLang == option.tag,
                        onClick = { speechLang = option.tag },
                        colors = RadioButtonDefaults.colors(selectedColor = JarvisCyan)
                    )
                    Text(option.displayName, color = JarvisText, fontSize = 13.sp)
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "WhatsApp/Call se pehle tasdeeq",
                        color = JarvisText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Safety ke liye ON rakhne ki salah hai (haan/yes ke baad hi send/call hoga).",
                        color = JarvisAmber,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = confirmations,
                    onCheckedChange = { confirmations = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisMint)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Reboot ke baad auto-start",
                        color = JarvisText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "Phone restart hone par Jarvis khud chalu ho jayega.",
                        color = JarvisTextMuted,
                        fontSize = 11.sp
                    )
                }
                Switch(
                    checked = autoStart,
                    onCheckedChange = { autoStart = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = JarvisCyan)
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Wake Word Section
        SettingsSection(title = "Wake Word ('Hey Shahid' — Offline, Zero Extra Key)") {
            Text(
                text = "Vosk Offline ko koi API key ya AccessKey nahi chahiye — poori tarah phone ke andar chalta hai.",
                color = JarvisMint,
                fontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            WakeWordEngineType.entries.forEach { engine ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { wakeEngine = engine }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = wakeEngine == engine,
                        onClick = { wakeEngine = engine },
                        colors = RadioButtonDefaults.colors(selectedColor = JarvisCyan)
                    )
                    Text(engine.displayName, color = JarvisText, fontSize = 13.sp)
                }
            }

            if (wakeEngine == WakeWordEngineType.VOSK || wakeEngine == WakeWordEngineType.PORCUPINE) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = voskPath,
                    onValueChange = { voskPath = it },
                    label = { Text("Vosk model folder path (koi key nahi chahiye)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tip: vosk-model-small-en-in-0.4 unzip karke app files/vosk-model folder mein rakhein (default path automatic mil jaata hai).",
                    color = JarvisTextMuted,
                    fontSize = 11.sp
                )
            }

            if (wakeEngine == WakeWordEngineType.PORCUPINE) {
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = picovoiceKey,
                    onValueChange = { picovoiceKey = it },
                    label = { Text("Picovoice AccessKey (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = fieldColors
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { ppnPicker.launch("*/*") },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, JarvisCyan),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = JarvisCyan)
                ) {
                    Text(
                        if (picovoicePpnPath.isBlank()) "Custom 'Hey Shahid' .ppn File Chunein"
                        else "Badlein (.ppn saved)"
                    )
                }
                if (picovoicePpnPath.isNotBlank()) {
                    Text("Saved: $picovoicePpnPath", color = JarvisMint, fontSize = 11.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        Button(
            onClick = {
                val updated = settings.copy(
                    geminiApiKey = apiKey.trim(),
                    modelName = modelName.trim().ifBlank { AppSettings.DEFAULT_MODEL },
                    speechLanguageTag = speechLang,
                    confirmationsEnabled = confirmations,
                    autoStartService = autoStart,
                    wakeWordEngine = wakeEngine,
                    picovoiceAccessKey = picovoiceKey.trim(),
                    picovoiceKeywordPath = picovoicePpnPath.trim(),
                    voskModelPath = voskPath.trim()
                )
                onSave(updated)
                JarvisForegroundService.sendAction(context, JarvisForegroundService.ACTION_RELOAD_WAKE_WORD)
                Toast.makeText(context, "Settings save ho gayin!", Toast.LENGTH_SHORT).show()
                onBack()
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = JarvisCyan,
                contentColor = Color(0xFF00141A)
            )
        ) {
            Text("Settings Save Karein", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = JarvisSurface),
        border = BorderStroke(1.dp, JarvisBorder),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                color = JarvisCyan,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}
