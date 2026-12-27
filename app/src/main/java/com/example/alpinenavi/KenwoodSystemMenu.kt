package com.example.alpinenavi

import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext

private val KenwoodMenuNavy = Color(0xFF030B1D)
private val KenwoodMenuBlue = Color(0xFF1674C8)
private val KenwoodMenuCyan = Color(0xFF65D9FF)
private val KenwoodMenuText = Color(0xFFF1F5FB)

@Composable
fun KenwoodSystemMenu(
    navigating: Boolean,
    onClose: () -> Unit,
    onSettings: () -> Unit,
    onEndGuidance: () -> Unit,
    onRoute: () -> Unit,
    onDestinationSearch: () -> Unit,
    onGuidanceSettings: () -> Unit,
    onAudioSection: (String) -> Unit,
    startPage: Int = 0
) {
    var page by remember(startPage) { mutableIntStateOf(startPage.coerceIn(0, 2)) }
    var fadeTarget by remember { mutableFloatStateOf(0f) }
    val context = LocalContext.current
    val fade by animateFloatAsState(fadeTarget, animationSpec = tween(420), label = "kenwoodMenuFade")
    LaunchedEffect(Unit) { fadeTarget = 1f }
    BackHandler(enabled = true) {
        Sfx.play(Sfx.MENU)
        onClose()
    }

    // Cover the map immediately, then fade in the KENWOOD system surface.
    Box(
        Modifier.fillMaxSize().background(Color.Black).zIndex(1000f)
            .pointerInput(onSettings) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    // 下向きスワイプはメニュー画面の上端からのみ受け付ける。
                    if (down.position.y <= size.height * 0.14f) {
                        var previousY = down.position.y
                        var draggedDown = 0f
                        var opened = false
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            val deltaY = change.position.y - previousY
                            previousY = change.position.y
                            if (deltaY > 0f) draggedDown += deltaY
                            else if (deltaY < 0f) draggedDown = 0f
                            if (!opened && draggedDown >= 76.dp.toPx()) {
                                change.consume()
                                opened = true
                                Sfx.play(Sfx.MENU)
                                page = 0
                                onSettings()
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
            }
    ) {
        BoxWithConstraints(
            Modifier.fillMaxSize().alpha(fade)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF010716), Color(0xFF081B3C), Color(0xFF02091B))
                    )
                )
        ) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFF087BDF).copy(alpha = 0.34f), Color(0xFF063B81).copy(alpha = 0.12f), Color.Transparent)
                    ),
                    radius = size.width * 0.58f,
                    center = Offset(size.width * 0.48f, size.height * 0.52f)
                )
                val sweepA = Path().apply {
                    moveTo(-size.width * 0.06f, size.height * 0.72f)
                    cubicTo(size.width * 0.28f, size.height * 0.57f, size.width * 0.60f, size.height * 0.50f, size.width * 1.08f, size.height * 0.28f)
                }
                drawPath(
                    sweepA,
                    Brush.linearGradient(listOf(Color(0xFF1465C0).copy(alpha = 0.04f), Color(0xFF168AFF).copy(alpha = 0.28f), Color(0xFF61CFFF).copy(alpha = 0.05f))),
                    style = Stroke(width = size.height * 0.13f)
                )
                val sweepB = Path().apply {
                    moveTo(-size.width * 0.05f, size.height * 0.91f)
                    cubicTo(size.width * 0.35f, size.height * 0.73f, size.width * 0.71f, size.height * 0.73f, size.width * 1.06f, size.height * 0.54f)
                }
                drawPath(sweepB, Color(0xFF1C85D9).copy(alpha = 0.20f), style = Stroke(width = size.height * 0.026f))
            }

            Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().height(62.dp)
                        .background(Color(0xAA020813))
                        .border(1.dp, Color(0x557CB7E3))
                ) {
                    Text(
                        "MENU",
                        color = Color.White,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = 1.8.sp,
                        modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp)
                            .clickable { Sfx.play(Sfx.MENU); onClose() }
                    )
                    // 独立した四角いボタンをなくし、写真どおり中央に下向きダブルシェブロンと文字。
                    Column(
                        Modifier.align(Alignment.Center).clickable {
                            Sfx.play(Sfx.CLICK)
                            page = 0
                            onSettings()
                        }.padding(horizontal = 14.dp, vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Canvas(Modifier.width(34.dp).height(13.dp)) {
                            val ink = Color(0xFFB5ECFF)
                            val stroke = 1.8.dp.toPx()
                            drawLine(ink, Offset(size.width * 0.10f, 0f), Offset(size.width * 0.50f, size.height * 0.72f), stroke)
                            drawLine(ink, Offset(size.width * 0.50f, size.height * 0.72f), Offset(size.width * 0.90f, 0f), stroke)
                            drawLine(ink.copy(alpha = 0.72f), Offset(size.width * 0.10f, size.height * 0.30f), Offset(size.width * 0.50f, size.height), stroke)
                            drawLine(ink.copy(alpha = 0.72f), Offset(size.width * 0.50f, size.height), Offset(size.width * 0.90f, size.height * 0.30f), stroke)
                        }
                        Text(
                            "情報・設定",
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                    }
                    Row(
                        Modifier.align(Alignment.CenterEnd).padding(end = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        KenwoodHeaderButton(
                            text = "案内終了",
                            enabled = navigating,
                            modifier = Modifier.width(132.dp).height(44.dp)
                        ) { onEndGuidance() }
                        KenwoodHeaderButton(
                            text = "ルート",
                            enabled = navigating,
                            modifier = Modifier.width(112.dp).height(44.dp)
                        ) { onRoute() }
                    }
                }

                Box(
                    Modifier.fillMaxSize().pointerInput(page) {
                        var horizontalDrag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, dragAmount ->
                                horizontalDrag += dragAmount
                                change.consume()
                            },
                            onDragEnd = {
                                when (page) {
                                    0 -> when {
                                        horizontalDrag < -72f -> { Sfx.play(Sfx.CLICK); page = 2 }
                                        horizontalDrag > 72f -> { Sfx.play(Sfx.CLICK); page = 1 }
                                    }
                                    1 -> if (horizontalDrag < -72f) {
                                        Sfx.play(Sfx.CLICK); page = 0
                                    }
                                    2 -> if (horizontalDrag > 72f) {
                                        Sfx.play(Sfx.CLICK); page = 0
                                    }
                                }
                                horizontalDrag = 0f
                            },
                            onDragCancel = { horizontalDrag = 0f }
                        )
                    }
                ) {
                    // The side chevrons move between the three real KENWOOD menu surfaces.
                    KenwoodEdgeArrow(
                        label = "≫",
                        modifier = Modifier.align(Alignment.CenterStart).width(52.dp).height(100.dp),
                        enabled = page == 0 || page == 2
                    ) {
                        page = if (page == 0) 1 else 0
                    }
                    KenwoodEdgeArrow(
                        label = "≪",
                        modifier = Modifier.align(Alignment.CenterEnd).width(52.dp).height(100.dp),
                        enabled = page == 0 || page == 1
                    ) {
                        page = if (page == 0) 2 else 0
                    }

                    AnimatedContent(
                        targetState = page,
                        modifier = Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 16.dp),
                        transitionSpec = {
                            // Home -> destination search enters from the right and travels left,
                            // matching the right-to-left navigation motion of the KENWOOD unit.
                            val enteringDestination = initialState == 0 && targetState == 2
                            val returningFromDestination = initialState == 2 && targetState == 0
                            val enter = when {
                                enteringDestination -> slideInHorizontally(tween(420)) { it } + fadeIn(tween(300))
                                returningFromDestination -> slideInHorizontally(tween(420)) { -it } + fadeIn(tween(300))
                                targetState > initialState -> slideInHorizontally(tween(420)) { -it } + fadeIn(tween(300))
                                else -> slideInHorizontally(tween(420)) { it } + fadeIn(tween(300))
                            }
                            val exit = when {
                                enteringDestination -> slideOutHorizontally(tween(420)) { -it } + fadeOut(tween(250))
                                returningFromDestination -> slideOutHorizontally(tween(420)) { it } + fadeOut(tween(250))
                                targetState > initialState -> slideOutHorizontally(tween(420)) { it } + fadeOut(tween(250))
                                else -> slideOutHorizontally(tween(420)) { -it } + fadeOut(tween(250))
                            }
                            enter togetherWith exit
                        },
                        label = "kenwoodMenuPageSlide"
                    ) { currentPage ->
                        when (currentPage) {
                            0 -> KenwoodHomeMenuPage(
                                onSource = { page = 1 },
                                onCustom = {
                                    Toast.makeText(context, "カスタムメニューは後ほど実装します", Toast.LENGTH_SHORT).show()
                                },
                                onSearch = { page = 2 },
                                onSubMenu = onSettings,
                                onPhone = { onAudioSection("PHONE") }
                            )
                            1 -> KenwoodSourceMenuPage(
                                onBluetooth = {
                                    Toast.makeText(context, "Bluetooth Audioは後ほど実装します", Toast.LENGTH_SHORT).show()
                                },
                                onSd = {
                                    Toast.makeText(context, "SDは後ほど実装します", Toast.LENGTH_SHORT).show()
                                },
                                onBrowser = {
                                    Toast.makeText(context, "マルチAVブラウザは後ほど実装します", Toast.LENGTH_SHORT).show()
                                },
                                onWireless = { onAudioSection("MIRROR") }
                            )
                            else -> KenwoodDestinationMenuPage(
                                onSearch = { destination ->
                                    if (destination == "name") {
                                        onDestinationSearch()
                                    } else {
                                        Toast.makeText(context, "この検索項目は順次対応します", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KenwoodHeaderButton(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier.background(
            if (enabled) Color(0xA9182E4A) else Color(0x77333A43),
            RoundedCornerShape(4.dp)
        ).border(
            1.dp,
            if (enabled) Color(0xFF7799B7) else Color(0xFF525B66),
            RoundedCornerShape(4.dp)
        ).clickable(enabled = enabled) {
            Sfx.play(Sfx.CLICK)
            onClick()
        }.padding(horizontal = 8.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = if (enabled) KenwoodMenuText else Color(0xFF737D88),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun KenwoodEdgeArrow(
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier.zIndex(3f)
            .background(Color(0x77030A16))
            .border(1.dp, Color(0x556FA8D6))
            .clickable(enabled = enabled) {
                Sfx.play(Sfx.CLICK)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (enabled) KenwoodMenuCyan else Color(0xFF52606C), fontSize = 30.sp, fontWeight = FontWeight.Light)
    }
}

@Composable
private fun KenwoodHomeMenuPage(
    onSource: () -> Unit,
    onCustom: () -> Unit,
    onSearch: () -> Unit,
    onSubMenu: () -> Unit,
    onPhone: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            Modifier.weight(0.70f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KenwoodMainTile(
                title = "ソース切替",
                icon = "source",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = onSource
            )
            KenwoodMainTile(
                title = "カスタムメニュー",
                icon = "custom",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = onCustom
            )
            KenwoodMainTile(
                title = "目的地検索",
                icon = "search",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                onClick = onSearch
            )
        }
        Row(
            Modifier.weight(0.30f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            KenwoodBottomMenuItem("Voice", "mic", enabled = false, Modifier.weight(1f)) {}
            KenwoodBottomMenuItem("サブメニュー", "panel", enabled = true, Modifier.weight(1f), onSubMenu)
            KenwoodBottomMenuItem("電話メニュー", "phone", enabled = true, Modifier.weight(1f), onPhone)
            KenwoodBottomMenuItem("ドライブレコーダー", "camera", enabled = false, Modifier.weight(1f)) {}
        }
    }
}

@Composable
private fun KenwoodMainTile(
    title: String,
    icon: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.clickable {
            Sfx.play(Sfx.CLICK)
            onClick()
        }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier.fillMaxWidth(0.92f).weight(1f)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0xFF3C9BE0).copy(alpha = 0.28f), Color(0xFF071A36).copy(alpha = 0.72f), Color.Transparent)
                    )
                ),
            contentAlignment = Alignment.Center
        ) {
            KenwoodMainTileIcon(icon, Modifier.fillMaxHeight(0.82f).aspectRatio(1f))
        }
        Text(title, color = KenwoodMenuText, fontSize = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun KenwoodMainTileIcon(type: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val glow = Brush.linearGradient(listOf(Color(0xFF0B3158), Color(0xFF6BD7F5), Color(0xFF0A2B50)))
        when (type) {
            "source" -> {
                val frame = Color(0xFF77DFFF)
                val glass = Brush.linearGradient(
                    listOf(Color(0xFF2B83B8).copy(alpha = 0.82f), Color(0xFF071C36).copy(alpha = 0.94f))
                )
                // 上段: MUSIC。ガラス面の中に譜符を独自ベクターで描く。
                val music = Offset(w * 0.34f, h * 0.04f)
                val musicSize = Size(w * 0.32f, h * 0.35f)
                drawRoundRect(glass, music, musicSize, CornerRadius(w * 0.025f))
                drawRoundRect(frame.copy(alpha = 0.75f), music, musicSize, CornerRadius(w * 0.025f), style = Stroke(w * 0.018f))
                val stemX = w * 0.53f
                val stemTop = h * 0.11f
                drawLine(Color(0xFFFF8CD8), Offset(stemX, stemTop), Offset(stemX, h * 0.28f), w * 0.035f)
                drawLine(Color(0xFFFF8CD8), Offset(stemX, stemTop), Offset(w * 0.63f, h * 0.09f), w * 0.035f)
                drawCircle(Color(0xFFFF8CD8), w * 0.045f, Offset(w * 0.48f, h * 0.29f))
                drawCircle(Color(0xFFFF8CD8), w * 0.045f, Offset(w * 0.58f, h * 0.25f))

                // 左下: film strip。両端のパーフォレーションと中央の再生画面を描く。
                val film = Offset(w * 0.06f, h * 0.53f)
                val filmSize = Size(w * 0.39f, h * 0.35f)
                drawRoundRect(glass, film, filmSize, CornerRadius(w * 0.025f))
                drawRoundRect(frame.copy(alpha = 0.75f), film, filmSize, CornerRadius(w * 0.025f), style = Stroke(w * 0.018f))
                for (row in 0..3) {
                    val y = h * (0.58f + row * 0.075f)
                    drawRoundRect(Color(0xFFBFEFFF), Offset(w * 0.095f, y), Size(w * 0.045f, h * 0.045f), CornerRadius(w * 0.008f))
                    drawRoundRect(Color(0xFFBFEFFF), Offset(w * 0.36f, y), Size(w * 0.045f, h * 0.045f), CornerRadius(w * 0.008f))
                }
                drawRoundRect(Color(0xFF0A2948), Offset(w * 0.16f, h * 0.59f), Size(w * 0.18f, h * 0.23f), CornerRadius(w * 0.015f))
                val play = Path().apply {
                    moveTo(w * 0.225f, h * 0.635f)
                    lineTo(w * 0.225f, h * 0.785f)
                    lineTo(w * 0.315f, h * 0.710f)
                    close()
                }
                drawPath(play, Color(0xFFBFEFFF))

                // 右下: radio/tuner。周波数表示と目盛りを使い、文字や絵文字にはしない。
                val radio = Offset(w * 0.55f, h * 0.53f)
                val radioSize = Size(w * 0.39f, h * 0.35f)
                drawRoundRect(glass, radio, radioSize, CornerRadius(w * 0.025f))
                drawRoundRect(frame.copy(alpha = 0.75f), radio, radioSize, CornerRadius(w * 0.025f), style = Stroke(w * 0.018f))
                drawLine(Color(0xFF9DEFFF), Offset(w * 0.61f, h * 0.64f), Offset(w * 0.88f, h * 0.64f), w * 0.018f)
                drawCircle(Color(0xFF6AD5FF), w * 0.07f, Offset(w * 0.68f, h * 0.75f), style = Stroke(w * 0.022f))
                drawLine(Color(0xFFBFEFFF), Offset(w * 0.79f, h * 0.71f), Offset(w * 0.87f, h * 0.71f), w * 0.020f)
                drawLine(Color(0xFFBFEFFF), Offset(w * 0.79f, h * 0.78f), Offset(w * 0.87f, h * 0.78f), w * 0.020f)
            }
            "custom" -> {
                for (row in 0..2) for (col in 0..2) {
                    val x = w * (0.18f + col * 0.22f)
                    val y = h * (0.21f + row * 0.20f)
                    drawRoundRect(glow, Offset(x, y), Size(w * 0.16f, h * 0.14f), CornerRadius(w * 0.025f))
                }
                drawPath(
                    Path().apply {
                        moveTo(w * 0.20f, h * 0.79f)
                        cubicTo(w * 0.42f, h * 0.83f, w * 0.62f, h * 0.62f, w * 0.77f, h * 0.48f)
                    },
                    Color(0xFFD4F7FF),
                    style = Stroke(width = w * 0.07f)
                )
            }
            else -> {
                drawRoundRect(glow, Offset(w * 0.19f, h * 0.18f), Size(w * 0.60f, h * 0.58f), CornerRadius(w * 0.06f))
                drawCircle(Color(0xFFDAF6FF), w * 0.21f, Offset(w * 0.49f, h * 0.45f), style = Stroke(w * 0.09f))
                drawLine(Color(0xFFDAF6FF), Offset(w * 0.62f, h * 0.62f), Offset(w * 0.82f, h * 0.82f), w * 0.09f)
            }
        }
    }
}

@Composable
private fun KenwoodBottomMenuItem(
    title: String,
    icon: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier.fillMaxHeight()
            .background(if (enabled) Color(0x222C8BC4) else Color(0x22151C29))
            .border(width = 1.dp, color = Color(0x557A9AB8))
            .clickable(enabled = enabled) {
                Sfx.play(Sfx.CLICK)
                onClick()
            }
            .padding(horizontal = 5.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(Modifier.size(30.dp)) {
            val ink = if (enabled) Color(0xFFEAF6FF) else Color(0xFF566170)
            when (icon) {
                "mic" -> {
                    drawRoundRect(ink, Offset(size.width * 0.38f, size.height * 0.10f), Size(size.width * 0.24f, size.height * 0.53f), CornerRadius(size.width * 0.12f))
                    drawArc(ink, 0f, 180f, false, Offset(size.width * 0.25f, size.height * 0.26f), Size(size.width * 0.50f, size.height * 0.60f), style = Stroke(size.width * 0.07f))
                }
                "panel" -> drawRoundRect(ink, Offset(size.width * 0.12f, size.height * 0.20f), Size(size.width * 0.76f, size.height * 0.60f), CornerRadius(2.dp.toPx()), style = Stroke(2.dp.toPx()))
                "phone" -> {
                    drawArc(ink, 120f, 220f, false, Offset(size.width * 0.18f, size.height * 0.15f), Size(size.width * 0.64f, size.height * 0.70f), style = Stroke(4.dp.toPx()))
                }
                else -> {
                    drawRoundRect(ink, Offset(size.width * 0.09f, size.height * 0.24f), Size(size.width * 0.82f, size.height * 0.50f), CornerRadius(3.dp.toPx()), style = Stroke(2.dp.toPx()))
                    drawCircle(ink, size.width * 0.12f, Offset(size.width * 0.50f, size.height * 0.49f))
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            title,
            color = if (enabled) KenwoodMenuText else Color(0xFF687382),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun KenwoodSourceMenuPage(
    onBluetooth: () -> Unit,
    onSd: () -> Unit,
    onBrowser: () -> Unit,
    onWireless: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("ソース切替", color = KenwoodMenuText, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            KenwoodSourceTile("Bluetooth Audio", "bluetooth", Modifier.weight(1f).fillMaxHeight(), onBluetooth)
            KenwoodSourceTile("SD", "sd", Modifier.weight(1f).fillMaxHeight(), onSd)
        }
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
            KenwoodSourceTile("マルチAVブラウザ", "browser", Modifier.weight(1f).fillMaxHeight(), onBrowser)
            KenwoodSourceTile("Wireless Mirroring", "wireless", Modifier.weight(1f).fillMaxHeight(), onWireless)
        }
    }
}

@Composable
private fun KenwoodSourceTile(title: String, icon: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.background(Color(0x1A0F8ED4), RoundedCornerShape(3.dp))
            .clickable {
                Sfx.play(Sfx.CLICK)
                onClick()
            }.padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            KenwoodSourceIcon(icon, Modifier.fillMaxHeight(0.76f).aspectRatio(1f))
        }
        Text(title, color = KenwoodMenuText, fontSize = 19.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun KenwoodSourceIcon(type: String, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val blocks = listOf(Color(0xFF0B344E), Color(0xFF145B7D), Color(0xFF0A273A))
        for (i in 0..2) {
            drawRect(blocks[i], Offset(w * (0.12f + i * 0.09f), h * (0.67f - i * 0.07f)), Size(w * 0.15f, h * 0.23f))
        }
        when (type) {
            "bluetooth" -> {
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFB1E8F7), Color(0xFF126BC1))), Offset(w * 0.35f, h * 0.08f), Size(w * 0.32f, h * 0.75f), CornerRadius(w * 0.06f))
                drawPath(Path().apply {
                    moveTo(w * 0.51f, h * 0.12f); lineTo(w * 0.70f, h * 0.31f); lineTo(w * 0.51f, h * 0.48f)
                    lineTo(w * 0.70f, h * 0.65f); lineTo(w * 0.51f, h * 0.82f); moveTo(w * 0.51f, h * 0.12f); lineTo(w * 0.51f, h * 0.82f)
                    moveTo(w * 0.33f, h * 0.30f); lineTo(w * 0.51f, h * 0.48f); moveTo(w * 0.33f, h * 0.66f); lineTo(w * 0.51f, h * 0.48f)
                }, Color.White, style = Stroke(w * 0.045f))
            }
            "sd" -> {
                val card = Path().apply {
                    moveTo(w * 0.32f, h * 0.13f); lineTo(w * 0.61f, h * 0.13f); lineTo(w * 0.72f, h * 0.27f)
                    lineTo(w * 0.72f, h * 0.83f); lineTo(w * 0.28f, h * 0.83f); lineTo(w * 0.28f, h * 0.22f); close()
                }
                drawPath(card, Brush.verticalGradient(listOf(Color(0xFF55B4FF), Color(0xFF0A5EA5))))
                for (i in 0..3) drawLine(Color(0xFFD9F5FF), Offset(w * (0.36f + i * 0.075f), h * 0.13f), Offset(w * (0.36f + i * 0.075f), h * 0.24f), w * 0.025f)
            }
            "browser" -> {
                drawCircle(Color(0xFF44B8C8), w * 0.27f, Offset(w * 0.39f, h * 0.44f), style = Stroke(w * 0.08f))
                drawCircle(Color(0xFF79C7A6), w * 0.27f, Offset(w * 0.61f, h * 0.44f), style = Stroke(w * 0.08f))
                drawCircle(Color(0xFFB9CA78), w * 0.27f, Offset(w * 0.50f, h * 0.44f), style = Stroke(w * 0.08f))
            }
            else -> {
                drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF4DA6E4), Color(0xFF092A54))), Offset(w * 0.13f, h * 0.16f), Size(w * 0.74f, h * 0.55f), CornerRadius(w * 0.05f))
                drawArc(Color.White, 220f, 100f, false, Offset(w * 0.30f, h * 0.28f), Size(w * 0.40f, h * 0.38f), style = Stroke(w * 0.035f))
                drawArc(Color.White, 220f, 100f, false, Offset(w * 0.40f, h * 0.38f), Size(w * 0.20f, h * 0.20f), style = Stroke(w * 0.035f))
            }
        }
    }
}

@Composable
private fun KenwoodDestinationMenuPage(onSearch: (String) -> Unit) {
    Column(Modifier.fillMaxSize().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("目的地検索", color = KenwoodMenuText, fontSize = 24.sp, fontWeight = FontWeight.Medium)
        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(0.62f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KenwoodDestinationTile("名称", "name", Modifier.weight(1f).fillMaxHeight()) { onSearch("name") }
                    KenwoodDestinationTile("ジャンル", "genre", Modifier.weight(1f).fillMaxHeight()) { onSearch("genre") }
                    KenwoodDestinationTile("住所", "address", Modifier.weight(1f).fillMaxHeight()) { onSearch("address") }
                }
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KenwoodDestinationTile("電話番号", "phone", Modifier.weight(1f).fillMaxHeight()) { onSearch("phone") }
                    KenwoodDestinationTile("履歴", "history", Modifier.weight(1f).fillMaxHeight()) { onSearch("history") }
                    KenwoodDestinationTile("登録地点", "saved", Modifier.weight(1f).fillMaxHeight()) { onSearch("saved") }
                }
            }
            Column(Modifier.weight(0.38f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KenwoodDestinationSideTile("スポットブラウザ", "pin", Modifier.weight(1f).fillMaxWidth()) { onSearch("spot") }
                KenwoodDestinationSideTile("おでかけプラン", "bag", Modifier.weight(1f).fillMaxWidth()) { onSearch("plan") }
                KenwoodDestinationSideTile("目的地履歴", "history", Modifier.weight(1f).fillMaxWidth()) { onSearch("destination_history") }
            }
        }
    }
}

@Composable
private fun KenwoodDestinationTile(title: String, icon: String, modifier: Modifier, onSearch: () -> Unit) {
    Column(
        modifier.background(Color(0x221C4365)).border(1.dp, Color(0x5576A5C6))
            .clickable { Sfx.play(Sfx.CLICK); onSearch() }.padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            when (icon) {
                "name" -> "⌕"; "genre" -> "Ⅱ"; "address" -> "⌖"
                "phone" -> "☎"; "history" -> "◷"; else -> "▤"
            },
            color = Color(0xFFB7E6FF), fontSize = 34.sp, fontWeight = FontWeight.Light
        )
        Text(title, color = KenwoodMenuText, fontSize = 17.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}

@Composable
private fun KenwoodDestinationSideTile(title: String, icon: String, modifier: Modifier, onSearch: () -> Unit) {
    Row(
        modifier.background(Color(0x88313944)).border(1.dp, Color(0x665D748D))
            .clickable { Sfx.play(Sfx.CLICK); onSearch() }.padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(if (icon == "pin") "📍" else if (icon == "bag") "▣" else "◷", color = Color(0xFFBFE7F9), fontSize = 28.sp)
        Text(title, color = KenwoodMenuText, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}
