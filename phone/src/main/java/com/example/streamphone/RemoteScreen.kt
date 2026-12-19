package com.example.streamphone

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

private enum class Phase { Connecting, Code, Ready, Failed }

@Composable
internal fun RemoteScreen(activity: ComponentActivity, tv: Tv, exit: () -> Unit) {
    BackHandler(onBack = exit)
    var visible by remember { mutableStateOf(false) }
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, _ ->
            visible = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    if (!visible) return
    var attempt by remember { mutableIntStateOf(0) }
    var pairAgain by remember { mutableStateOf(false) }
    key(tv.id, tv.host, attempt) {
        val remote = remember { TvRemote(activity, tv) }
        val commands = remember { Channel<() -> Unit>(20) }
        val answer = remember { CompletableDeferred<String>() }
        var code by remember { mutableStateOf("") }
        var failure by remember { mutableStateOf("") }
        var phase by remember { mutableStateOf(Phase.Connecting) }
        DisposableEffect(remote) {
            onDispose {
                commands.close()
                remote.close()
            }
        }
        LaunchedEffect(remote) {
            try {
                if (pairAgain || !remote.paired) {
                    withContext(Dispatchers.IO) { remote.beginPair() }
                    phase = Phase.Code
                    val entered = answer.await()
                    phase = Phase.Connecting
                    withContext(Dispatchers.IO) { remote.confirm(entered) }
                    pairAgain = false
                }
                coroutineScope {
                    val writer = launch(Dispatchers.IO) {
                        try {
                            for (command in commands) command()
                        } finally {
                            remote.close()
                        }
                    }
                    try {
                        withContext(Dispatchers.IO) {
                            remote.listen { this@coroutineScope.launch { phase = Phase.Ready } }
                        }
                    } finally {
                        writer.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val causes = generateSequence<Throwable>(e) { it.cause }.take(8).toList()
                android.util.Log.w("StreamRemote", "Remote failed at $phase: " +
                    causes.joinToString(" / ") { it.javaClass.simpleName })
                failure = when {
                    causes.any { it is java.net.SocketTimeoutException } ->
                        "TV remote timed out. Check the TV and Wi-Fi, then retry."
                    causes.any { it is java.net.ConnectException || it is java.net.NoRouteToHostException } ->
                        "TV remote service is unreachable. Check Wi-Fi and Android TV Remote Service."
                    causes.any { it is java.security.GeneralSecurityException || it is javax.net.ssl.SSLHandshakeException } ->
                        "Remote authentication failed. Select Pair again and enter the new TV code."
                    e is IllegalArgumentException -> "Invalid TV code. Request a new code with Pair again."
                    phase == Phase.Ready -> "TV closed the connection. Select Retry to reconnect."
                    else -> "TV remote disconnected. Retry or select Pair again for a new code."
                }
                phase = Phase.Failed
            } finally {
                remote.close()
            }
        }

        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = exit) { Text("‹  Controller") }
                    Spacer(Modifier.weight(1f))
                    RemoteToggle(true, exit)
                }
                Text(tv.name, style = MaterialTheme.typography.headlineSmall)
                Text(tv.host, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(12.dp))
                when (phase) {
                    Phase.Connecting -> LinearProgressIndicator()
                    Phase.Code -> {
                        Text("Enter the six characters shown on your TV.")
                        OutlinedTextField(code, { code = it.uppercase().filter { c -> c in "0123456789ABCDEF" }.take(6) },
                            label = { Text("TV pairing code") }, singleLine = true)
                        Button(onClick = { answer.complete(code) }, enabled = code.length == 6) { Text("Pair remote") }
                        TextButton(onClick = { attempt++ }) { Text("New code") }
                    }
                    Phase.Failed -> {
                        Text(failure)
                        Row {
                            TextButton(onClick = { pairAgain = false; attempt++ }) { Text("Retry") }
                            TextButton(onClick = { pairAgain = true; attempt++ }) { Text("Pair again") }
                        }
                    }
                    Phase.Ready -> if (remote.legacyPairing) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Connected", color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = { pairAgain = true; attempt++ }) { Text("Pair again") }
                        }
                    } else Text("Connected", color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(12.dp))
                RemotePad(phase == Phase.Ready, remote.keyboardAvailable,
                    type = { value -> commands.trySend { remote.typeText(value) }.isSuccess },
                    send = { code -> commands.trySend { remote.press(code) } })
            }
        }
    }
}

@Composable
private fun RemotePad(enabled: Boolean, keyboard: Boolean, type: (String) -> Boolean, send: (Int) -> Unit) {
    var panel by remember { mutableStateOf("") }
    var touch by remember { mutableStateOf(false) }
    LaunchedEffect(enabled) { if (!enabled) panel = "" }
    val body = Color(0xFF171C25)
    val key = Color(0xFF2B3342)
    val gold = Color(0xFFFFCB5C)
    @Composable
    fun control(label: String, glyph: String, code: Int, filled: Boolean = true, accent: Color = Color.White) {
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        var repeated by remember { mutableStateOf(false) }
        LaunchedEffect(pressed, enabled) {
            if (pressed && enabled && (code in 19..22 || code in 24..25 || code in 166..167)) {
                repeated = false
                delay(400)
                while (isActive) {
                    repeated = true
                    send(code)
                    delay(140)
                }
            }
        }
        IconButton(
            interactionSource = interaction,
            onClick = {
                if (code < 0) panel = label
                else if (!repeated) send(code)
                repeated = false
            }, enabled = enabled,
            modifier = Modifier.size(48.dp).background(if (filled) key else Color.Transparent, CircleShape)
                .semantics { contentDescription = label }
        ) {
            val tint = accent.copy(alpha = if (enabled) 1f else .45f)
            if (code == 26 || code == 164 || code == 3) {
                Canvas(Modifier.size(24.dp)) {
                    scale(size.width / 24f, pivot = Offset.Zero) {
                        val stroke = Stroke(width = 2f, cap = StrokeCap.Round)
                        when (code) {
                            26 -> {
                                drawArc(tint, -55f, 290f, false, Offset(3f, 3f),
                                    androidx.compose.ui.geometry.Size(18f, 18f), style = stroke)
                                drawLine(tint, Offset(12f, 2f), Offset(12f, 11f), 2f, StrokeCap.Round)
                            }
                            164 -> {
                                drawPath(Path().apply {
                                    moveTo(2f, 9f); lineTo(6f, 9f); lineTo(12f, 4f)
                                    lineTo(12f, 20f); lineTo(6f, 15f); lineTo(2f, 15f); close()
                                }, tint, style = stroke)
                                drawLine(tint, Offset(16f, 9f), Offset(22f, 15f), 2f)
                                drawLine(tint, Offset(16f, 15f), Offset(22f, 9f), 2f)
                            }
                            3 -> drawPath(Path().apply {
                                moveTo(3f, 11f); lineTo(12f, 3f); lineTo(21f, 11f)
                                lineTo(21f, 21f); lineTo(15f, 21f); lineTo(15f, 14f)
                                lineTo(9f, 14f); lineTo(9f, 21f); lineTo(3f, 21f); close()
                            }, tint, style = stroke)
                        }
                    }
                }
            } else Text(glyph, fontSize = if (glyph.length > 2) 13.sp else if (code == 175) 18.sp else 24.sp,
                fontWeight = FontWeight.Medium, color = tint)
        }
    }
    Column(Modifier.widthIn(max = 286.dp).fillMaxWidth().background(body, RoundedCornerShape(40.dp))
        .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            control("Power", "", 26, accent = Color(0xFFFF8989))
            TextButton(onClick = { touch = !touch }, enabled = enabled) {
                Text(if (touch) "D-pad" else "Touchpad", color = gold)
            }
            control("Mute", "", 164)
        }
        if (touch) {
            Box(Modifier.size(202.dp).background(key, RoundedCornerShape(28.dp))
                .semantics { contentDescription = "Swipe to navigate, tap to select" }
                .pointerInput(enabled) {
                    if (enabled) detectTapGestures { send(23) }
                }.pointerInput(enabled) {
                    var distance = Offset.Zero
                    if (enabled) detectDragGestures(onDragStart = { distance = Offset.Zero }) { change, delta ->
                        change.consume()
                        distance += delta
                        if (distance.getDistance() >= 30.dp.toPx()) {
                            val (x, y) = distance
                            send(if (kotlin.math.abs(x) > kotlin.math.abs(y)) {
                                if (x > 0) 22 else 21
                            } else if (y > 0) 20 else 19)
                            distance = Offset.Zero
                        }
                    }
                }, contentAlignment = Alignment.Center) {
                Text("Swipe to navigate\nTap to select", color = Color.White)
            }
        } else Box(Modifier.size(202.dp).background(key, CircleShape).padding(5.dp)) {
            @Composable fun arrow(place: Alignment, name: String, glyph: String, code: Int) {
                Box(Modifier.align(place)) { control(name, glyph, code, false) }
            }
            arrow(Alignment.TopCenter, "Up", "▲", 19)
            arrow(Alignment.CenterStart, "Left", "◀", 21)
            arrow(Alignment.CenterEnd, "Right", "▶", 22)
            arrow(Alignment.BottomCenter, "Down", "▼", 20)
            Button(onClick = { send(23) }, enabled = enabled,
                modifier = Modifier.align(Alignment.Center).size(94.dp).border(3.dp, gold, CircleShape),
                colors = ButtonDefaults.buttonColors(containerColor = body, contentColor = Color.White,
                    disabledContainerColor = body, disabledContentColor = Color.Gray),
                contentPadding = PaddingValues(0.dp), shape = CircleShape) { Text("OK", fontSize = 20.sp) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            control("Back", "←", 4)
            control("Home", "", 3)
            control("Settings", "⚙", 176)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            control("Previous", "⏮︎", 88)
            control("Play or pause", "⏯︎", 85, accent = gold)
            control("Next", "⏭︎", 87)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            control("Rewind", "⏪︎", 89)
            control("Stop", "■", 86)
            control("Fast forward", "⏩︎", 90)
        }
        Row(Modifier.fillMaxWidth().background(key, CircleShape).padding(3.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            control("Volume down", "−", 25, false)
            control("Assistant", "Assist", 219, false, gold)
            control("Volume up", "+", 24, false)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            control("Captions", "CC", 175)
            control("Menu", "☰", 82)
            control("Keyboard", "⌨︎", -1, accent = gold)
        }
        TextButton(onClick = { panel = "More controls" }, enabled = enabled) {
            Text("More  ·  123, channels, input", color = gold)
        }
    }
    if (panel.isNotEmpty() && enabled) {
        AlertDialog(onDismissRequest = { panel = "" }, title = { Text(panel) },
            confirmButton = { TextButton(onClick = { panel = "" }) { Text("Done") } },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (panel == "Keyboard") {
                        var value by remember { mutableStateOf("") }
                        Text(if (keyboard) "Select a text field on the TV first." else "This TV does not offer remote text entry.")
                        OutlinedTextField(value, { if (it.length <= 1024) value = it },
                            singleLine = true, enabled = keyboard, label = { Text("Text for TV") })
                        Button(enabled = keyboard && value.isNotEmpty(),
                            onClick = { if (type(value)) value = "" }) { Text("Send text") }
                        Row {
                            TextButton(onClick = { send(67) }) { Text("Delete") }
                            TextButton(onClick = { send(66) }) { Text("Enter") }
                        }
                    } else {
                        for (row in 0..2) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            for (n in 1..3) {
                                val digit = row * 3 + n
                                control(digit.toString(), digit.toString(), 7 + digit)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            control("Channel down", "CH−", 167)
                            control("Zero", "0", 7)
                            control("Channel up", "CH+", 166)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            control("Search", "Search", 84)
                            control("Audio track", "Audio", 222)
                            control("TV input", "Input", 178)
                        }
                    }
                }
            })
    }
}


@Composable
internal fun RemoteToggle(active: Boolean, toggle: () -> Unit) {
    OutlinedIconToggleButton(
        checked = active,
        onCheckedChange = { toggle() },
        modifier = Modifier.semantics { contentDescription = "TV remote" },
        colors = IconButtonDefaults.outlinedIconToggleButtonColors(
            checkedContainerColor = MaterialTheme.colorScheme.primary,
            checkedContentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        val ink = LocalContentColor.current
        Canvas(Modifier.size(24.dp)) {
            val u = size.width / 24f
            drawRoundRect(ink, Offset(6*u, u), androidx.compose.ui.geometry.Size(12*u, 22*u),
                androidx.compose.ui.geometry.CornerRadius(5*u), style = Stroke(1.8f*u))
            drawCircle(ink, 3*u, Offset(12*u, 8*u), style = Stroke(1.6f*u))
            for (x in listOf(10, 14)) for (y in listOf(15, 18))
                drawCircle(ink, u, Offset(x*u, y*u))
        }
    }
}
