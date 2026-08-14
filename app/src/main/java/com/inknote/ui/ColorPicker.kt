package com.inknote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions

/** Uygulama boyunca hatırlanan son kullanılan renkler. */
object RecentColors {
    val list = mutableStateOf(
        listOf(
            0xFF111111.toInt(), 0xFFE53935.toInt(), 0xFF1E88E5.toInt(),
            0xFF43A047.toInt(), 0xFFFB8C00.toInt(), 0xFF8E24AA.toInt()
        )
    )

    fun push(color: Int) {
        val cur = list.value.toMutableList()
        cur.remove(color)
        cur.add(0, color)
        list.value = cur.take(14)
    }
}

private val PALETTE: List<Int> = buildList {
    // gri tonları
    listOf(
        0xFF000000, 0xFF212121, 0xFF424242, 0xFF616161, 0xFF9E9E9E,
        0xFFBDBDBD, 0xFFE0E0E0, 0xFFFFFFFF
    ).forEach { add(it.toInt()) }
    // renk çemberi (12 ton x 4 parlaklık)
    val hues = listOf(0f, 20f, 40f, 60f, 90f, 140f, 170f, 195f, 220f, 260f, 290f, 325f)
    val steps = listOf(Triple(1f, 1f, 1f), Triple(1f, 0.78f, 1f), Triple(0.55f, 1f, 1f), Triple(0.28f, 1f, 1f))
    for (s in steps) for (h in hues) add(Color.hsv(h, s.first, s.second).toArgb())
}

@Composable
fun ColorPickerPanel(
    initial: Int,
    onColor: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val initHsv = remember(initial) {
        val out = FloatArray(3)
        android.graphics.Color.colorToHSV(initial, out)
        out
    }
    var hue by remember { mutableFloatStateOf(initHsv[0]) }
    var sat by remember { mutableFloatStateOf(initHsv[1]) }
    var value by remember { mutableFloatStateOf(initHsv[2]) }
    var alpha by remember { mutableFloatStateOf(android.graphics.Color.alpha(initial) / 255f) }

    val current = Color.hsv(hue, sat, value, alpha)
    val currentArgb = current.toArgb()

    var hexText by remember { mutableStateOf(argbToHex(initial)) }

    Column(Modifier.padding(16.dp).fillMaxWidth()) {

        Text("Renk Seç", style = MaterialTheme.typography.titleMedium)

        // ---- Doygunluk / Parlaklık alanı ----
        Box(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .aspectRatio(1.5f)
                .clip(RoundedCornerShape(12.dp))
                .pointerInput(hue) {
                    detectTapGestures { off ->
                        sat = (off.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (off.y / size.height).coerceIn(0f, 1f)
                        hexText = argbToHex(Color.hsv(hue, sat, value, alpha).toArgb())
                    }
                }
                .pointerInput(hue) {
                    detectDragGestures { change, _ ->
                        sat = (change.position.x / size.width).coerceIn(0f, 1f)
                        value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                        hexText = argbToHex(Color.hsv(hue, sat, value, alpha).toArgb())
                    }
                }
        ) {
            Canvas(Modifier.matchParentSize()) {
                drawRect(
                    Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f)))
                )
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val cx = sat * size.width
                val cy = (1f - value) * size.height
                drawCircle(Color.White, radius = 11f, center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                drawCircle(Color.Black, radius = 14f, center = Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5f))
            }
        }

        // ---- Ton (hue) ----
        GradientSlider(
            brush = Brush.horizontalGradient(
                (0..12).map { Color.hsv(it * 30f % 360f, 1f, 1f) }
            ),
            fraction = hue / 360f,
            onChange = {
                hue = it * 360f
                hexText = argbToHex(Color.hsv(hue, sat, value, alpha).toArgb())
            },
            label = "Ton"
        )

        // ---- Saydamlık ----
        GradientSlider(
            brush = Brush.horizontalGradient(
                listOf(Color.hsv(hue, sat, value, 0f), Color.hsv(hue, sat, value, 1f))
            ),
            fraction = alpha,
            onChange = {
                alpha = it
                hexText = argbToHex(Color.hsv(hue, sat, value, alpha).toArgb())
            },
            label = "Saydamlık"
        )

        // ---- Hex + önizleme ----
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(current)
                    .border(1.dp, Color(0x33000000), RoundedCornerShape(10.dp))
            )
            OutlinedTextField(
                value = hexText,
                onValueChange = { t ->
                    hexText = t.uppercase().filter { it.isLetterOrDigit() || it == '#' }.take(9)
                    parseHex(hexText)?.let { argb ->
                        val out = FloatArray(3)
                        android.graphics.Color.colorToHSV(argb, out)
                        hue = out[0]; sat = out[1]; value = out[2]
                        alpha = android.graphics.Color.alpha(argb) / 255f
                    }
                },
                label = { Text("HEX (#AARRGGBB)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.padding(start = 12.dp).fillMaxWidth()
            )
        }

        // ---- RGB değerleri ----
        Text(
            "R ${android.graphics.Color.red(currentArgb)}   " +
                "G ${android.graphics.Color.green(currentArgb)}   " +
                "B ${android.graphics.Color.blue(currentArgb)}   " +
                "A ${android.graphics.Color.alpha(currentArgb)}",
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 8.dp)
        )

        // ---- Son kullanılanlar ----
        val recents by RecentColors.list
        if (recents.isNotEmpty()) {
            Text("Son kullanılanlar", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
            LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(recents.size) { i ->
                    Swatch(recents[i]) { c ->
                        val out = FloatArray(3)
                        android.graphics.Color.colorToHSV(c, out)
                        hue = out[0]; sat = out[1]; value = out[2]
                        alpha = android.graphics.Color.alpha(c) / 255f
                        hexText = argbToHex(c)
                    }
                }
            }
        }

        // ---- Hazır palet ----
        Text("Palet", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 12.dp))
        LazyRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(PALETTE.size) { i ->
                Swatch(PALETTE[i]) { c ->
                    val out = FloatArray(3)
                    android.graphics.Color.colorToHSV(c, out)
                    hue = out[0]; sat = out[1]; value = out[2]
                    alpha = 1f
                    hexText = argbToHex(c)
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onDismiss) { Text("Vazgeç") }
            Button(
                onClick = {
                    RecentColors.push(currentArgb)
                    onColor(currentArgb)
                },
                modifier = Modifier.padding(start = 8.dp)
            ) { Text("Kullan") }
        }
    }
}

@Composable
private fun Swatch(color: Int, onPick: (Int) -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .background(Color(color))
            .border(1.dp, Color(0x33000000), CircleShape)
            .clickable { onPick(color) }
    )
}

@Composable
private fun GradientSlider(
    brush: Brush,
    fraction: Float,
    onChange: (Float) -> Unit,
    label: String
) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall)
        Box(
            Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(15.dp))
                .pointerInput(Unit) {
                    detectTapGestures { off -> onChange((off.x / size.width).coerceIn(0f, 1f)) }
                }
                .pointerInput(Unit) {
                    detectDragGestures { ch, _ -> onChange((ch.position.x / size.width).coerceIn(0f, 1f)) }
                }
        ) {
            Canvas(Modifier.matchParentSize()) {
                drawRect(brush)
                val x = fraction * size.width
                drawCircle(Color.White, radius = size.height / 2f - 3f, center = Offset(x, size.height / 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(3.5f))
            }
        }
    }
}

fun argbToHex(argb: Int): String = String.format("#%08X", argb)

fun parseHex(text: String): Int? {
    val t = text.removePrefix("#")
    return try {
        when (t.length) {
            6 -> (0xFF000000.toInt() or t.toInt(16))
            8 -> t.toLong(16).toInt()
            else -> null
        }
    } catch (e: Exception) { null }
}
