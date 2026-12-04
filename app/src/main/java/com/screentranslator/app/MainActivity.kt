package com.screentranslator.app

import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("screen_translator", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { ScreenTranslatorApp() }
    }

    @Composable
    private fun ScreenTranslatorApp() {
        val context = LocalContext.current
        var isRunning by remember { mutableStateOf(false) }
        var settingsOpen by remember { mutableStateOf(false) }
        var sourceLanguage by remember { mutableStateOf(LanguageCatalog.defaultSource) }
        var targetLanguage by remember { mutableStateOf(LanguageCatalog.defaultTarget) }
        var recognizedText by remember { mutableStateOf("Ready to translate") }
        var translatedText by remember { mutableStateOf("Start screen capture to begin") }
        var statusText by remember { mutableStateOf("") }
        var sourceExpanded by remember { mutableStateOf(false) }
        var targetExpanded by remember { mutableStateOf(false) }
        var saveHistory by remember { mutableStateOf(prefs.getBoolean("save_history", true)) }
        var overlayEnabled by remember { mutableStateOf(prefs.getBoolean("overlay", false)) }
        var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", true)) }
        var intervalMs by remember { mutableLongStateOf(prefs.getLong("interval_ms", 1500L)) }

        val history = remember { mutableStateListOf<String>().apply { addAll(readHistory()) } }

        DisposableEffect(Unit) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    when (intent?.action) {
                        ScreenTranslationService.RESULT_ACTION -> {
                            val source = intent.getStringExtra(ScreenTranslationService.EXTRA_SOURCE) ?: ""
                            val translated = intent.getStringExtra("translated") ?: ""
                            recognizedText = source
                            translatedText = translated
                            if (saveHistory && source.isNotBlank() && translated.isNotBlank()) {
                                val entry = "$source\u001f$translated"
                                history.remove(entry)
                                history.add(0, entry)
                                while (history.size > 50) history.removeAt(history.lastIndex)
                                saveHistory(history)
                            }
                        }
                        ScreenTranslationService.STATUS_ACTION -> {
                            statusText = intent.getStringExtra("status") ?: ""
                            if (statusText.contains("running", ignoreCase = true)) isRunning = true
                            if (statusText.contains("stopped", ignoreCase = true) || statusText.contains("failed", ignoreCase = true)) isRunning = false
                        }
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(ScreenTranslationService.RESULT_ACTION)
                addAction(ScreenTranslationService.STATUS_ACTION)
            }
            LocalBroadcastManager.getInstance(context).registerReceiver(receiver, filter)
            onDispose { LocalBroadcastManager.getInstance(context).unregisterReceiver(receiver) }
        }

        val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val overlayPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            overlayEnabled = Build.VERSION.SDK_INT >= 23 && Settings.canDrawOverlays(context)
            prefs.edit().putBoolean("overlay", overlayEnabled).apply()
        }
        val projectionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                isRunning = true
                val intent = Intent(context, ScreenTranslationService::class.java).apply {
                    putExtra(ScreenTranslationService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ScreenTranslationService.EXTRA_DATA, result.data)
                    putExtra(ScreenTranslationService.EXTRA_SOURCE, sourceLanguage.code)
                    putExtra(ScreenTranslationService.EXTRA_TARGET, targetLanguage.code)
                    putExtra(ScreenTranslationService.EXTRA_INTERVAL_MS, intervalMs)
                    putExtra(ScreenTranslationService.EXTRA_OVERLAY, overlayEnabled)
                }
                ContextCompat.startForegroundService(context, intent)
            } else {
                statusText = "Screen capture cancelled"
            }
        }

        val startCapture: () -> Unit = {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
            if (overlayEnabled && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                overlayPermission.launch(intent)
            } else {
                val manager = context.getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(manager.createScreenCaptureIntent())
            }
        }

        val bg = Color(0xFF080D1B)
        val panel = Color(0xFF111A2E)
        val panel2 = Color(0xFF17233B)
        val accent = Color(0xFF7C9BFF)
        val mint = Color(0xFF55D6B0)
        var selectedTab by remember { mutableIntStateOf(0) }

        MaterialTheme(colorScheme = darkColorScheme(
            primary = accent, secondary = mint, background = bg, surface = panel,
            onBackground = Color(0xFFF2F5FF), onSurface = Color(0xFFF2F5FF)
        )) {
            Scaffold(
                containerColor = bg,
                bottomBar = {
                    NavigationBar(containerColor = Color(0xFF0D1527), contentColor = Color.White) {
                        NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Home") })
                        NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 }, icon = { Icon(Icons.Default.History, null) }, label = { Text("History") })
                        NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 }, icon = { Icon(Icons.Default.Tune, null) }, label = { Text("Settings") })
                    }
                }
            ) { padding ->
                Column(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF101A32), bg, Color(0xFF080D1B))))
                        .padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
                ) {
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(15.dp), color = Color(0xFF1D2D50), modifier = Modifier.size(46.dp)) {
                            Box(contentAlignment = Alignment.Center) { Icon(Icons.Default.Translate, null, tint = accent, modifier = Modifier.size(25.dp)) }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("LINGUA", color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                            Text("LIVE SCREEN TRANSLATOR", color = Color(0xFF8495B8), fontSize = 9.sp, letterSpacing = 1.5.sp)
                        }
                        Surface(shape = RoundedCornerShape(50), color = if (isRunning) Color(0xFF153D37) else Color(0xFF202B42)) {
                            Row(Modifier.padding(horizontal = 11.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(7.dp).background(if (isRunning) mint else Color(0xFF71809D), RoundedCornerShape(50)))
                                Spacer(Modifier.width(7.dp)); Text(if (isRunning) "LIVE" else "READY", color = if (isRunning) mint else Color(0xFFAFBCD4), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(26.dp))

                    if (selectedTab == 0) {
                        Text("Your screen,", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("understood.", color = accent, fontSize = 29.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.width(8.dp)); Icon(Icons.Default.AutoAwesome, null, tint = mint, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Translate text from any app in real time.", color = Color(0xFF91A0BC), fontSize = 13.sp)
                        Spacer(Modifier.height(22.dp))

                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = panel) {
                            Column(Modifier.padding(18.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("TRANSLATION PAIR", color = Color(0xFF91A3C4), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                                    Spacer(Modifier.weight(1f)); Icon(Icons.Default.SwapHoriz, null, tint = accent)
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    LanguageCard(Modifier.weight(1f), "FROM", sourceLanguage, sourceExpanded, { sourceExpanded = it }, { sourceLanguage = it; sourceExpanded = false }, true)
                                    Icon(Icons.Default.ArrowForward, null, tint = Color(0xFF7285AA), modifier = Modifier.size(18.dp))
                                    LanguageCard(Modifier.weight(1f), "TO", targetLanguage, targetExpanded, { targetExpanded = it }, { targetLanguage = it; targetExpanded = false }, true)
                                }
                            }
                        }
                        Spacer(Modifier.height(14.dp))

                        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = panel2) {
                            Column(Modifier.padding(18.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("LIVE TRANSLATION", color = Color(0xFF91A3C4), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                                        Text(if (isRunning) "Listening to your screen" else "Ready when you are", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Surface(shape = RoundedCornerShape(14.dp), color = Color(0xFF24365B)) { Icon(Icons.Default.GraphicEq, null, tint = mint, modifier = Modifier.padding(11.dp).size(23.dp)) }
                                }
                                Spacer(Modifier.height(17.dp))
                                Text("DETECTED TEXT", color = mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(recognizedText, color = Color(0xFFDCE5F8), fontSize = 14.sp, lineHeight = 21.sp)
                                HorizontalDivider(Modifier.padding(vertical = 14.dp), color = Color(0xFF2A3957))
                                Text("TRANSLATION", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Spacer(Modifier.height(6.dp))
                                Text(translatedText, color = Color.White, fontSize = 17.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(14.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { copyText(context, translatedText) }, modifier = Modifier.weight(1f), enabled = translatedText.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Copy") }
                                    OutlinedButton(onClick = { shareText(context, translatedText) }, modifier = Modifier.weight(1f), enabled = translatedText.isNotBlank(), shape = RoundedCornerShape(12.dp)) { Icon(Icons.Default.Share, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Share") }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                if (isRunning) {
                                    context.stopService(Intent(context, ScreenTranslationService::class.java)); isRunning = false
                                    statusText = "Screen capture stopped"
                                } else startCapture()
                            },
                            modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(17.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = if (isRunning) Color(0xFFB94765) else Color(0xFF547BFF))
                        ) {
                            Icon(if (isRunning) Icons.Default.Stop else Icons.Default.PlayArrow, null)
                            Spacer(Modifier.width(9.dp)); Text(if (isRunning) "Stop live translation" else "Start live translation", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        if (statusText.isNotBlank()) { Spacer(Modifier.height(9.dp)); Text(statusText, color = Color(0xFF9BAAC5), fontSize = 12.sp) }
                        Spacer(Modifier.height(15.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FeatureTile(Modifier.weight(1f), Icons.Default.FlashOn, "Quick capture", "Tap to translate", accent)
                            FeatureTile(Modifier.weight(1f), Icons.Default.Security, "On-device OCR", "Local text detection", mint)
                        }
                        Spacer(Modifier.height(22.dp))
                        Text("PRIVATE BY DESIGN", color = Color(0xFF7284A6), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                        Spacer(Modifier.height(5.dp))
                        Text("OCR and translation run on your device after the language model is available.", color = Color(0xFF8797B4), fontSize = 12.sp, lineHeight = 18.sp)
                    } else if (selectedTab == 1) {
                        Text("Your history", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text("Recently translated text", color = Color(0xFF91A0BC), fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        if (history.isEmpty()) {
                            EmptyState("No translations yet", "Your saved translations will appear here.", Icons.Default.History)
                        } else {
                            history.forEach { entry ->
                                val parts = entry.split('\u001f', limit = 2)
                                Surface(Modifier.fillMaxWidth().padding(bottom = 10.dp), color = panel, shape = RoundedCornerShape(18.dp)) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text(parts.getOrElse(0) { "" }, color = Color(0xFFB7C5DF), fontSize = 13.sp, lineHeight = 19.sp)
                                        Spacer(Modifier.height(8.dp)); Text(parts.getOrElse(1) { "" }, color = Color.White, fontSize = 15.sp, lineHeight = 22.sp)
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { IconButton(onClick = { copyText(context, parts.getOrElse(1) { "" }) }) { Icon(Icons.Default.ContentCopy, "Copy", tint = accent) } }
                                    }
                                }
                            }
                            OutlinedButton(onClick = { history.clear(); prefs.edit().remove("history").apply() }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.DeleteSweep, null); Spacer(Modifier.width(8.dp)); Text("Clear history") }
                        }
                    } else {
                        Text("Preferences", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                        Text("Make Lingua work your way", color = Color(0xFF91A0BC), fontSize = 13.sp)
                        Spacer(Modifier.height(18.dp))
                        Surface(Modifier.fillMaxWidth(), color = panel, shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                                Text("CAPTURE PERFORMANCE", color = Color(0xFF91A3C4), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                                Text("Refresh interval", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    listOf(500L to "Fast", 1500L to "Balanced", 3000L to "Saver").forEach { (ms, label) ->
                                        FilterChip(selected = intervalMs == ms, onClick = { intervalMs = ms; prefs.edit().putLong("interval_ms", ms).apply() }, label = { Text(label) })
                                    }
                                }
                                HorizontalDivider(color = Color(0xFF2A3957))
                                SettingSwitch("Floating overlay", "Show translation controls over other apps", overlayEnabled) { checked ->
                                    overlayEnabled = checked; prefs.edit().putBoolean("overlay", checked).apply()
                                    if (checked && Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(context)) overlayPermission.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
                                }
                                SettingSwitch("Save local history", "Keep recent translations on this device", saveHistory) { checked -> saveHistory = checked; prefs.edit().putBoolean("save_history", checked).apply(); if (!checked) { history.clear(); prefs.edit().remove("history").apply() } }
                                OutlinedButton(onClick = {
                                    val download = Intent(context, ScreenTranslationService::class.java).setAction(ScreenTranslationService.ACTION_DOWNLOAD)
                                        .putExtra(ScreenTranslationService.EXTRA_SOURCE, sourceLanguage.code).putExtra(ScreenTranslationService.EXTRA_TARGET, targetLanguage.code)
                                    ContextCompat.startForegroundService(context, download)
                                }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.CloudDownload, null); Spacer(Modifier.width(8.dp)); Text("Download offline language models") }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Surface(Modifier.fillMaxWidth(), color = panel, shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.padding(16.dp)) {
                                Text("ABOUT", color = Color(0xFF91A3C4), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp)
                                Spacer(Modifier.height(8.dp)); Text("Lingua Screen Translator", color = Color.White, fontWeight = FontWeight.SemiBold)
                                Text("Version 2.0 • On-device OCR & translation", color = Color(0xFF8797B4), fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }

    @Composable
    private fun FeatureTile(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, tint: Color) {
        Surface(modifier, color = Color(0xFF111A2E), shape = RoundedCornerShape(17.dp)) {
            Row(Modifier.padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp)); Spacer(Modifier.width(9.dp))
                Column { Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Color(0xFF8797B4), fontSize = 10.sp) }
            }
        }
    }

    @Composable
    private fun EmptyState(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
        Surface(Modifier.fillMaxWidth(), color = Color(0xFF111A2E), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, tint = Color(0xFF7C9BFF), modifier = Modifier.size(34.dp)); Spacer(Modifier.height(10.dp))
                Text(title, color = Color.White, fontWeight = FontWeight.SemiBold); Text(subtitle, color = Color(0xFF8797B4), fontSize = 12.sp, textAlign = TextAlign.Center)
            }
        }
    }

    @Composable
    private fun SettingSwitch(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title, color = Color.White, fontWeight = FontWeight.Medium); Text(subtitle, color = Color(0xFF8797B4), fontSize = 11.sp) }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }

    private fun readHistory(): List<String> = prefs.getString("history", "")?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
    private fun saveHistory(history: List<String>) { prefs.edit().putString("history", history.joinToString("\n")).apply() }

    private fun copyText(context: Context, text: String) { (context.getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("translation", text)) }
    private fun shareText(context: Context, text: String) { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share translation")) }

    @Composable
    private fun LanguageCard(modifier: Modifier, label: String, selected: Language, expanded: Boolean, onExpand: (Boolean) -> Unit, onSelect: (Language) -> Unit, dark: Boolean) {
        Box(modifier) {
            OutlinedButton(onClick = { onExpand(true) }, modifier = Modifier.fillMaxWidth().height(74.dp), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.outlinedButtonColors(containerColor = if (dark) Color(0xFF1A2540) else Color.White)) {
                Column(horizontalAlignment = Alignment.Start) { Text(label, color = if (dark) Color(0xFF7F92B6) else Color(0xFF66779B), fontSize = 10.sp); Spacer(Modifier.height(3.dp)); Text(selected.nativeName, color = if (dark) Color.White else Color(0xFF17233D), fontWeight = FontWeight.SemiBold, maxLines = 1) }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { onExpand(false) }, modifier = Modifier.background(if (dark) Color(0xFF1A2540) else Color.White).width(220.dp).heightIn(max = 420.dp)) {
                LanguageCatalog.all.forEach { language -> DropdownMenuItem(text = { Text(language.nativeName, color = if (dark) Color.White else Color(0xFF17233D)) }, onClick = { onSelect(language) }) }
            }
        }
    }

    @Composable
    private fun TextCard(title: String, text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, accent: Color, dark: Boolean) {
        Surface(Modifier.fillMaxWidth().heightIn(min = 118.dp), shape = RoundedCornerShape(18.dp), color = if (dark) Color(0xFF18243F) else Color.White) {
            Column(Modifier.padding(16.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(7.dp)); Text(title, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold) }; Spacer(Modifier.height(12.dp)); Text(text, color = if (dark) Color(0xFFE9EFFA) else Color(0xFF17233D), fontSize = 16.sp, lineHeight = 23.sp) }
        }
    }
}
