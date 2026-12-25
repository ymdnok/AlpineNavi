package com.example.alpinenavi

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture

private val SettingsBg = Color(0xFF0B1424)
private val SettingsCard = Color(0xFF15243A)
private val SettingsLine = Color(0xFF30415A)
private val SettingsAccent = Color(0xFFF1F4F8)

@Composable
fun AlpineSettingsScreen(
    dayMode: String,
    landmarkSet: Set<String>,
    landmarkOptions: List<Pair<String, String>>,
    navigationVolume: Float,
    effectsVolume: Float,
    effectSoundProfile: String,
    onClose: () -> Unit,
    enableKenwoodSwipeClose: Boolean = false,
    onDayModeChange: (String) -> Unit,
    onLandmarkChange: (String, Boolean) -> Unit,
    onHomeLauncher: () -> Unit,
    onNavigationVolumeChange: (Float) -> Unit,
    onEffectsVolumeChange: (Float) -> Unit,
    onEffectSoundProfileChange: (String) -> Unit,
    onUiClick: () -> Unit
) {
    var showLandmarks by remember { mutableStateOf(false) }
    var navVolume by remember(navigationVolume) { mutableFloatStateOf(navigationVolume) }
    var fxVolume by remember(effectsVolume) { mutableFloatStateOf(effectsVolume) }

    if (showLandmarks) {
        AlpineLandmarkSettingsScreen(
            landmarkSet = landmarkSet,
            landmarkOptions = landmarkOptions,
            onBack = { onUiClick(); showLandmarks = false },
            enableKenwoodSwipeClose = enableKenwoodSwipeClose,
            onSwipeClose = onClose,
            onLandmarkChange = { key, enabled -> onUiClick(); onLandmarkChange(key, enabled) }
        )
        return
    }

    Column(
        Modifier.fillMaxSize()
            .kenwoodSwipeUpToClose(enableKenwoodSwipeClose, onClose)
            .background(SettingsBg)
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("設定", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { onUiClick(); onClose() }) {
                Text("閉じる  ✕", color = SettingsAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SettingsCardBlock("ナビ機能", Modifier.weight(1.1f)) {
                    SettingsActionRow("ランドマークの表示設定", "施設ごとのON・OFFを設定", {
                        onUiClick()
                        showLandmarks = true
                    })
                    HorizontalDivider(color = SettingsLine)
                    Text("昼・夜モード", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("auto" to "自動", "day" to "昼", "night" to "夜").forEach { (key, label) ->
                            val selected = dayMode == key
                            Surface(onClick = { onUiClick(); onDayModeChange(key) },
                                color = if (selected) SettingsAccent.copy(alpha = .22f) else SettingsBg,
                                shape = RoundedCornerShape(7.dp), border = BorderStroke(1.dp, if (selected) SettingsAccent else SettingsLine),
                                modifier = Modifier.weight(1f)) {
                                Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                                    Text(label, color = if (selected) SettingsAccent else Color.LightGray,
                                        fontSize = 15.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
                SettingsCardBlock("システム設定", Modifier.weight(.8f)) {
                    SettingsActionRow("ホームランチャーとして設定", "ホームアプリの選択画面を開く", {
                        onUiClick()
                        onHomeLauncher()
                    })
                }
            }
            SettingsCardBlock("サウンド設定", Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                SettingsVolumeRow(
                    title = "音声案内の音量",
                    description = "案内前の音と音声ガイダンス",
                    value = navVolume,
                    onValueChange = { navVolume = it },
                    onValueChangeFinished = { onUiClick(); onNavigationVolumeChange(navVolume) }
                )
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = SettingsLine)
                Spacer(Modifier.height(12.dp))
                Text("効果音タイプ", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ALPINE", "KENWOOD").forEach { profile ->
                        val selected = effectSoundProfile == profile
                        Surface(
                            onClick = {
                                if (!selected) {
                                    onUiClick()
                                    onEffectSoundProfileChange(profile)
                                }
                            },
                            color = if (selected) SettingsAccent.copy(alpha = .22f) else SettingsBg,
                            shape = RoundedCornerShape(7.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) SettingsAccent else SettingsLine
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    profile,
                                    color = if (selected) SettingsAccent else Color.LightGray,
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                SettingsVolumeRow(
                    title = "効果音の音量",
                    description = if (effectSoundProfile == "KENWOOD") "クリック・メニュー・右左折警告音" else "クリック・メニュー・パネル・長押し音",
                    value = fxVolume,
                    onValueChange = { fxVolume = it },
                    onValueChangeFinished = { onUiClick(); onEffectsVolumeChange(fxVolume) }
                )
                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = SettingsLine)
                SettingsTestVoiceRow()
                }
                Text("音量は端末のメディア音量と連動します。", color = Color(0xFF9EADBE), fontSize = 12.sp)
            }
        }
    }
}


@Composable
private fun SettingsTestVoiceRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var ready by remember { mutableStateOf(false) }
    val engine = remember(context) {
        TextToSpeech(context) { status -> ready = status == TextToSpeech.SUCCESS }
    }
    DisposableEffect(engine) {
        onDispose {
            engine.stop()
            engine.shutdown()
        }
    }
    LaunchedEffect(engine, ready) {
        if (ready) {
            engine.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            engine.language = Locale.JAPAN
        }
    }
    SettingsActionRow(
        "テスト音声を再生",
        "車載スピーカーへの音声出力を確認",
        {
            if (ready) {
                engine.speak(
                    "ALPINAVの音声出力テストです。車載スピーカーから聞こえますか。",
                    TextToSpeech.QUEUE_FLUSH,
                    null,
                    "alpinav-sound-test"
                )
            } else {
                android.widget.Toast.makeText(context, "音声エンジンを準備中です", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    )
}

@Composable
private fun SettingsCardBlock(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().background(SettingsCard, RoundedCornerShape(10.dp))
        .border(1.dp, SettingsLine, RoundedCornerShape(10.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(title, color = SettingsAccent, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SettingsActionRow(title: String, detail: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = SettingsBg, shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, SettingsLine), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(detail, color = Color(0xFF9EADBE), fontSize = 11.sp)
            }
            Text("›", color = SettingsAccent, fontSize = 25.sp)
        }
    }
}

@Composable
private fun SettingsVolumeRow(
    title: String, description: String, value: Float,
    onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("${(value * 100).toInt()}%", color = SettingsAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Text(description, color = Color(0xFF9EADBE), fontSize = 11.sp)
        Slider(value = value, onValueChange = onValueChange, onValueChangeFinished = onValueChangeFinished, valueRange = 0f..1f,
            colors = SliderDefaults.colors(thumbColor = SettingsAccent, activeTrackColor = SettingsAccent,
                inactiveTrackColor = SettingsLine))
    }
}


@Composable
private fun AlpineLandmarkSettingsScreen(
    landmarkSet: Set<String>,
    landmarkOptions: List<Pair<String, String>>,
    onBack: () -> Unit,
    enableKenwoodSwipeClose: Boolean = false,
    onSwipeClose: (() -> Unit)? = null,
    onLandmarkChange: (String, Boolean) -> Unit
) {
    Column(
        Modifier.fillMaxSize()
            .kenwoodSwipeUpToClose(enableKenwoodSwipeClose, onSwipeClose ?: onBack)
            .background(SettingsBg)
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(52.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("ランドマーク表示設定", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBack) {
                Text("↩ 戻る", color = SettingsAccent, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("地図上に表示する施設を個別に設定できます", color = Color(0xFF9EADBE), fontSize = 14.sp)
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .background(SettingsCard, RoundedCornerShape(10.dp))
                .border(1.dp, SettingsLine, RoundedCornerShape(10.dp))
                .padding(horizontal = 16.dp)
        ) {
            landmarkOptions.forEachIndexed { index, (key, label) ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
                    Text(
                        if (key in landmarkSet) "ON" else "OFF",
                        color = if (key in landmarkSet) SettingsAccent else Color(0xFF9EADBE),
                        fontSize = 14.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = key in landmarkSet,
                        onCheckedChange = { enabled -> onLandmarkChange(key, enabled) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SettingsAccent,
                            checkedTrackColor = SettingsAccent.copy(alpha = .35f),
                            uncheckedThumbColor = Color(0xFF9EADBE),
                            uncheckedTrackColor = SettingsLine
                        )
                    )
                }
                if (index != landmarkOptions.lastIndex) {
                    HorizontalDivider(color = SettingsLine.copy(alpha = .65f))
                }
            }
        }
    }
}


private fun Modifier.kenwoodSwipeUpToClose(
    enabled: Boolean,
    onClose: () -> Unit
): Modifier = if (!enabled) this else pointerInput(enabled, onClose) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var previousY = down.position.y
        var upwardDistance = 0f
        var closed = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            val deltaY = change.position.y - previousY
            previousY = change.position.y
            if (deltaY < 0f) upwardDistance += deltaY
            else if (deltaY > 0f) upwardDistance = 0f
            if (!closed && upwardDistance <= -96.dp.toPx()) {
                change.consume()
                closed = true
                onClose()
            }
        } while (event.changes.any { it.pressed })
    }
}
