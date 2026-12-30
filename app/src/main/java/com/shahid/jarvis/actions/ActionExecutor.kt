package com.shahid.jarvis.actions

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.shahid.jarvis.accessibility.JarvisAccessibilityService
import com.shahid.jarvis.ai.ClaudeClient
import com.shahid.jarvis.data.AppSettings
import com.shahid.jarvis.data.JarvisAction
import kotlinx.coroutines.delay
import java.net.URLEncoder

data class ActionResult(
    val success: Boolean,
    val messageRomanUrdu: String,
    val spokenOverride: String? = null
)

/**
 * Executes every action type returned by Claude.
 * Respects cancellation flag and handles missing permissions / Accessibility Service cleanly.
 */
class ActionExecutor(
    private val context: Context,
    private val claudeClient: ClaudeClient
) {

    private var torchEnabled: Boolean = false

    suspend fun execute(
        action: JarvisAction,
        settings: AppSettings,
        isCancelled: () -> Boolean
    ): ActionResult {
        if (isCancelled()) return ActionResult(false, "Cancel kar diya gaya")

        return try {
            when (action) {
                is JarvisAction.OpenApp -> openApp(action.app)
                is JarvisAction.WhatsAppMessage -> sendWhatsAppMessage(action.contactName, action.message, isCancelled)
                is JarvisAction.CallContact -> callContact(action.contactName)
                is JarvisAction.YouTubePlay -> playYouTube(action.query, isCancelled)
                is JarvisAction.GoogleSearch -> googleSearch(action.query, settings)
                is JarvisAction.SetAlarm -> setAlarm(action)
                is JarvisAction.SetTimer -> setTimer(action)
                is JarvisAction.OpenUrl -> openUrl(action.url)
                is JarvisAction.ToggleSetting -> toggleSetting(action.setting, action.enabled)
                is JarvisAction.ReadScreen -> readScreen(action.question, settings)
                is JarvisAction.TapText -> tapText(action.text)
                is JarvisAction.Scroll -> scroll(action.direction)
                JarvisAction.Back -> performBack()
                JarvisAction.Home -> performHome()
            }
        } catch (e: Exception) {
            ActionResult(false, "Action fail ho gaya: ${e.message ?: "unknown error"}")
        }
    }

    private fun openApp(appOrPackage: String): ActionResult {
        val pm = context.packageManager
        val target = appOrPackage.trim()

        // 1. Direct package name match
        pm.getLaunchIntentForPackage(target)?.let { intent ->
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return ActionResult(true, "$target khol diya")
        }

        // 2. Fuzzy label match across installed launchable apps
        val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(mainIntent, 0)
        val needle = target.lowercase()

        val exact = apps.firstOrNull {
            it.loadLabel(pm).toString().trim().equals(target, ignoreCase = true)
        }
        val partial = exact ?: apps.firstOrNull {
            val label = it.loadLabel(pm).toString().lowercase()
            label.contains(needle) || needle.contains(label)
        }

        return if (partial != null) {
            val pkg = partial.activityInfo.packageName
            val launch = pm.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (launch != null) {
                context.startActivity(launch)
                ActionResult(true, "${partial.loadLabel(pm)} khol diya")
            } else {
                ActionResult(false, "$target kholne ka intent nahi mila")
            }
        } else {
            ActionResult(false, "$target app phone mein nahi mila")
        }
    }

    private suspend fun sendWhatsAppMessage(
        contactName: String,
        message: String,
        isCancelled: () -> Boolean
    ): ActionResult {
        val a11y = JarvisAccessibilityService.instance
            ?: return ActionResult(
                false,
                "WhatsApp automation ke liye Accessibility Service on karein."
            )

        val whatsappPkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { pkg ->
            context.packageManager.getLaunchIntentForPackage(pkg) != null
        } ?: return ActionResult(false, "Phone mein WhatsApp install nahi hai.")

        // Try direct chat opening via phone number lookup if Contacts permission is granted
        val phoneNumber = findContactPhoneNumber(contactName)
        var openedDirectly = false
        if (phoneNumber != null) {
            val digitsOnly = phoneNumber.replace(Regex("[^0-9+]"), "")
                .removePrefix("+")
            val normalizedDigits = if (digitsOnly.length == 10) "91$digitsOnly" else digitsOnly
            val encodedMsg = URLEncoder.encode(message, "UTF-8")
            val directIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://api.whatsapp.com/send?phone=$normalizedDigits&text=$encodedMsg")
            ).apply {
                setPackage(whatsappPkg)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching {
                context.startActivity(directIntent)
                true
            }.getOrDefault(false)
            if (started) {
                openedDirectly = true
            }
        }

        if (!openedDirectly) {
            val launch = context.packageManager.getLaunchIntentForPackage(whatsappPkg)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ?: return ActionResult(false, "WhatsApp khol nahi saka.")
            context.startActivity(launch)
        }

        if (isCancelled()) return ActionResult(false, "Cancel kar diya gaya")

        // If opened directly with text prefilled, wait a moment and tap Send
        return if (openedDirectly) {
            delay(1300)
            val result = a11y.automateWhatsAppSend(
                contactName = contactName,
                message = message,
                openedDirectlyToChat = true,
                isCancelled = isCancelled
            )
            result.fold(
                onSuccess = { ActionResult(true, "$contactName ko WhatsApp message bhej diya.") },
                onFailure = { err -> ActionResult(false, err.message ?: "WhatsApp send fail hua") }
            )
        } else {
            val result = a11y.automateWhatsAppSend(
                contactName = contactName,
                message = message,
                openedDirectlyToChat = false,
                isCancelled = isCancelled
            )
            result.fold(
                onSuccess = { ActionResult(true, "$contactName ko WhatsApp message bhej diya.") },
                onFailure = { err -> ActionResult(false, err.message ?: "WhatsApp send fail hua") }
            )
        }
    }

    private fun callContact(contactName: String): ActionResult {
        val number = findContactPhoneNumber(contactName)
            ?: if (contactName.any { it.isDigit() } && contactName.count { it.isDigit() } >= 5) {
                contactName.replace(Regex("[^0-9+]"), "")
            } else {
                return ActionResult(false, "Contacts mein '$contactName' ka number nahi mila.")
            }

        val hasCallPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED

        val intent = if (hasCallPermission) {
            Intent(Intent.ACTION_CALL, Uri.parse("tel:$number"))
        } else {
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        context.startActivity(intent)
        return if (hasCallPermission) {
            ActionResult(true, "$contactName ko call laga di.")
        } else {
            ActionResult(true, "$contactName ka number dialer mein khol diya. Phone permission dekar direct call enabled karein.")
        }
    }

    private suspend fun playYouTube(query: String, isCancelled: () -> Boolean): ActionResult {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val ytInstalled = context.packageManager.getLaunchIntentForPackage("com.google.android.youtube") != null

        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=$encoded")
        ).apply {
            if (ytInstalled) setPackage("com.google.android.youtube")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)

        val a11y = JarvisAccessibilityService.instance
        return if (ytInstalled && a11y != null) {
            val res = a11y.automateYouTubePlayFirstVideo(isCancelled)
            res.fold(
                onSuccess = { ActionResult(true, "YouTube par '$query' chala diya.") },
                onFailure = { err -> ActionResult(true, "YouTube search khol diya (${err.message}).") }
            )
        } else {
            ActionResult(true, "YouTube par '$query' search kar diya.")
        }
    }

    private suspend fun googleSearch(query: String, settings: AppSettings): ActionResult {
        val summaryResult = claudeClient.searchAndSummarize(settings, query)
        return summaryResult.fold(
            onSuccess = { summary ->
                ActionResult(
                    success = true,
                    messageRomanUrdu = summary,
                    spokenOverride = summary
                )
            },
            onFailure = {
                // Fallback: open Google search in browser
                val encoded = URLEncoder.encode(query, "UTF-8")
                openUrl("https://www.google.com/search?q=$encoded")
                ActionResult(true, "Google par '$query' khol diya.")
            }
        )
    }

    private fun setAlarm(action: JarvisAction.SetAlarm): ActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, action.hour)
            putExtra(AlarmClock.EXTRA_MINUTES, action.minute)
            if (action.label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            if (action.days.isNotEmpty()) putExtra(AlarmClock.EXTRA_DAYS, ArrayList(action.days))
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return ActionResult(true, "%02d:%02d ka alarm laga diya.".format(action.hour, action.minute))
    }

    private fun setTimer(action: JarvisAction.SetTimer): ActionResult {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, action.seconds)
            if (action.label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        val label = if (action.seconds >= 60 && action.seconds % 60 == 0) {
            "${action.seconds / 60} minute"
        } else {
            "${action.seconds} second"
        }
        return ActionResult(true, "$label ka timer shuru kar diya.")
    }

    private fun openUrl(rawUrl: String): ActionResult {
        val trimmed = rawUrl.trim()
        val normalized = if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val uri = Uri.parse(normalized)
        if (uri.scheme != "http" && uri.scheme != "https") {
            return ActionResult(false, "Sirf http ya https links khol sakta hoon.")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return ActionResult(true, "Link khol diya.")
    }

    @SuppressLint("MissingPermission")
    private fun toggleSetting(setting: String, enabled: Boolean?): ActionResult {
        return when (setting.lowercase()) {
            "flashlight", "torch", "light", "flash" -> toggleFlashlight(enabled)
            "wifi", "wi-fi" -> {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Intent(Settings.Panel.ACTION_WIFI)
                } else {
                    Intent(Settings.ACTION_WIFI_SETTINGS)
                }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
                ActionResult(true, "Wi-Fi panel khol diya.")
            }
            "bluetooth", "bt" -> {
                val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
                val adapter = bm?.adapter
                val canToggleLegacy = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
                    (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED)

                if (adapter != null && canToggleLegacy) {
                    val target = enabled ?: !adapter.isEnabled
                    val ok = runCatching {
                        @Suppress("DEPRECATION")
                        if (target) adapter.enable() else adapter.disable()
                    }.getOrDefault(false)
                    if (ok) {
                        return ActionResult(true, if (target) "Bluetooth on kar diya." else "Bluetooth off kar diya.")
                    }
                }
                context.startActivity(
                    Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                ActionResult(true, "Bluetooth settings khol di.")
            }
            else -> {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                ActionResult(true, "Settings khol di.")
            }
        }
    }

    private fun toggleFlashlight(enabled: Boolean?): ActionResult {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return ActionResult(false, "Flashlight available nahi hai.")
        val camId = cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return ActionResult(false, "Is phone par flashlight nahi mili.")

        val target = enabled ?: !torchEnabled
        return try {
            cm.setTorchMode(camId, target)
            torchEnabled = target
            ActionResult(true, if (target) "Flashlight on kar di." else "Flashlight off kar di.")
        } catch (e: Exception) {
            ActionResult(false, "Flashlight toggle fail: ${e.message}")
        }
    }

    private suspend fun readScreen(question: String, settings: AppSettings): ActionResult {
        val a11y = JarvisAccessibilityService.instance
            ?: return ActionResult(false, "Screen parhne ke liye Accessibility Service on karein.")
        val screenText = a11y.captureScreenText()
        if (screenText.isBlank()) {
            return ActionResult(false, "Screen par koi text nahi mila.")
        }
        val answer = claudeClient.answerAboutScreen(settings, screenText, question)
        return answer.fold(
            onSuccess = { reply ->
                ActionResult(true, reply, spokenOverride = reply)
            },
            onFailure = { err ->
                ActionResult(false, err.message ?: "Screen text analyze nahi ho saka.")
            }
        )
    }

    private fun tapText(text: String): ActionResult {
        val a11y = JarvisAccessibilityService.instance
            ?: return ActionResult(false, "Tap karne ke liye Accessibility Service on karein.")
        val ok = a11y.tapText(text)
        return if (ok) {
            ActionResult(true, "'$text' par tap kar diya.")
        } else {
            ActionResult(false, "Screen par '$text' nahi mila.")
        }
    }

    private fun scroll(direction: String): ActionResult {
        val a11y = JarvisAccessibilityService.instance
            ?: return ActionResult(false, "Scroll ke liye Accessibility Service on karein.")
        val ok = a11y.scroll(direction)
        return if (ok) {
            ActionResult(true, "$direction scroll kar diya.")
        } else {
            ActionResult(false, "Scroll nahi ho saka.")
        }
    }

    private fun performBack(): ActionResult {
        val a11y = JarvisAccessibilityService.instance
            ?: return ActionResult(false, "Back ke liye Accessibility Service on karein.")
        return if (a11y.performBack()) ActionResult(true, "Back kar diya.")
        else ActionResult(false, "Back action fail.")
    }

    private fun performHome(): ActionResult {
        val a11y = JarvisAccessibilityService.instance
            ?: return ActionResult(false, "Home ke liye Accessibility Service on karein.")
        return if (a11y.performHome()) ActionResult(true, "Home screen par aa gaye.")
        else ActionResult(false, "Home action fail.")
    }

    private fun findContactPhoneNumber(nameQuery: String): String? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED
        ) return null

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val needle = nameQuery.trim().lowercase()
        var bestMatch: String? = null

        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
            val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIdx)?.trim().orEmpty()
                val number = cursor.getString(numIdx)?.trim().orEmpty()
                if (displayName.equals(nameQuery, ignoreCase = true) && number.isNotEmpty()) {
                    return number
                }
                if (bestMatch == null && displayName.lowercase().contains(needle) && number.isNotEmpty()) {
                    bestMatch = number
                }
            }
        }
        return bestMatch
    }
}
