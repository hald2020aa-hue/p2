package io.github.hald2020aa.mdm.ui

import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Size
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as DrawSize
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Priority
import io.github.hald2020aa.mdm.core.Status
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Parts of the design keep the same left-to-right arrangement in both languages. */
@Composable
fun KeepLeftToRight(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr, content = content)
}

/** A rounded, bordered card; `lit` gives it the neon edge and halo. */
@Composable
fun Modifier.neon(accent: Color? = null, lit: Boolean = false, radius: Dp = 16.dp): Modifier {
    val p = LocalPalette.current
    val edge = accent ?: p.cyan
    val shape = RoundedCornerShape(radius)
    return this
        .drawBehind {
            if (lit && p.glow) {
                for (i in 3 downTo 1) {
                    val spread = i * 2.dp.toPx()
                    drawRoundRect(
                        color = edge.copy(alpha = 0.10f / i * 1.6f),
                        topLeft = Offset(-spread / 2, -spread / 2),
                        size = DrawSize(size.width + spread, size.height + spread),
                        cornerRadius = CornerRadius(radius.toPx() + spread / 2),
                        style = Stroke(spread),
                    )
                }
            }
        }
        .clip(shape)
        .background(
            Brush.verticalGradient(
                if (lit) listOf(edge.copy(alpha = 0.16f).compositeOver(p.cardTop), p.card) else listOf(p.cardTop, p.card),
            ),
        )
        .border(if (lit) 1.5.dp else 1.dp, if (lit) edge else (accent?.copy(alpha = 0.45f) ?: p.border), shape)
}

@Composable
fun Logo(size: Dp = 44.dp) {
    val p = LocalPalette.current
    Box(Modifier.size(size).neon(radius = 12.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(size * 0.2f)) {
            val w = this.size.width
            val h = this.size.height
            val m = Path().apply {
                moveTo(0f, h)
                lineTo(0f, h * 0.1f)
                lineTo(w / 2, h * 0.65f)
                lineTo(w, h * 0.1f)
                lineTo(w, h)
            }
            drawPath(
                m, Brush.linearGradient(listOf(p.cyan, p.purple)),
                style = Stroke(w * 0.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
    }
}

@Composable
fun Badge(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 1.dp),
        color = color.copy(alpha = 0.5f).compositeOver(Color.White),
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
    )
}

@Composable
fun SquareButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color? = null, size: Dp = 40.dp, onClick: () -> Unit) {
    Box(
        modifier.size(size).neon(radius = 12.dp).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = tint ?: LocalPalette.current.text, modifier = Modifier.size(size * 0.56f))
    }
}

/** A labelled button with the design's glowing edge. */
@Composable
fun NeonButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    accent: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val p = LocalPalette.current
    Row(
        modifier.alpha(if (enabled) 1f else 0.4f).neon(accent = accent, lit = accent != null && enabled, radius = 12.dp)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp), tint = accent ?: p.text)
            Spacer(Modifier.width(6.dp))
        }
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun ProgressLine(progress: Float?, color: Color, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(p.track, cornerRadius = r)
        val w = size.width * (progress ?: 0f)
        if (w > 0f) {
            drawRoundRect(
                Brush.horizontalGradient(listOf(color.copy(alpha = 0.75f), color), endX = w),
                size = DrawSize(w.coerceAtLeast(size.height), size.height), cornerRadius = r,
            )
        }
    }
}

@Composable
fun Ring(progress: Float, size: Dp, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().padding(6.dp)) {
            val stroke = this.size.width * 0.09f
            drawArc(p.track, 0f, 360f, false, style = Stroke(stroke))
            val sweep = 360f * progress.coerceIn(0f, 1f)
            if (p.glow) drawArc(p.cyan.copy(alpha = 0.25f), -90f, sweep, false, style = Stroke(stroke * 1.9f, cap = StrokeCap.Round))
            drawArc(Brush.sweepGradient(listOf(p.cyan, Color(0xFF2E8BFF), p.cyan)), -90f, sweep, false, style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

/** Speed over the last samples. Time runs left to right in both languages. */
@Composable
fun SpeedChart(samples: List<Long>, modifier: Modifier = Modifier, top: Long = 0, grid: Boolean = false) {
    val p = LocalPalette.current
    Canvas(modifier) {
        val max = maxOf(top, samples.maxOrNull() ?: 0L, 1L).toFloat()
        if (grid) {
            for (i in 0..5) {
                val y = size.height * i / 5
                drawLine(p.border, Offset(0f, y), Offset(size.width, y), 1f)
            }
            for (i in 0..10) {
                val x = size.width * i / 10
                drawLine(p.border.copy(alpha = 0.5f), Offset(x, 0f), Offset(x, size.height), 1f)
            }
        }
        if (samples.size < 2) return@Canvas
        val step = size.width / (samples.size - 1)
        val line = Path()
        samples.forEachIndexed { i, v ->
            val x = i * step
            val y = size.height - size.height * (if (top > 0) 1f else 0.95f) * (v / max)
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val area = Path().apply {
            addPath(line)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, Brush.verticalGradient(listOf(p.cyan.copy(alpha = 0.75f), p.cyan.copy(alpha = 0.04f))))
        if (p.glow) drawPath(line, p.cyan.copy(alpha = 0.3f), style = Stroke(6.dp.toPx()))
        drawPath(line, p.cyan, style = Stroke(2.dp.toPx()))
    }
}

@Composable
fun categoryColor(category: Category): Color {
    val p = LocalPalette.current
    return when (category) {
        Category.VIDEO -> Color(0xFF2E8BFF)
        Category.AUDIO -> p.purple
        Category.ARCHIVE -> p.yellow
        Category.DOCUMENT -> Color(0xFFFF8A3D)
        Category.APP -> p.green
        Category.IMAGE -> p.cyan
        Category.OTHER -> p.dim
    }
}

fun categoryIcon(category: Category): ImageVector = when (category) {
    Category.VIDEO -> Icons.Rounded.Movie
    Category.AUDIO -> Icons.Rounded.MusicNote
    Category.ARCHIVE -> Icons.Rounded.FolderZip
    Category.DOCUMENT -> Icons.Rounded.Description
    Category.APP -> Icons.Rounded.Android
    Category.IMAGE -> Icons.Rounded.Image
    Category.OTHER -> Icons.Rounded.InsertDriveFile
}

/** The finished file's own picture for videos and images; the kind's icon otherwise. */
@Composable
fun FileThumb(name: String, path: String?, ready: Boolean, size: Dp) {
    val category = Category.of(name)
    val color = categoryColor(category)
    val picture by produceState<ImageBitmap?>(null, path, ready) {
        value = if (!ready || path == null) null else withContext(Dispatchers.IO) { thumbnail(File(path), category) }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(color.copy(alpha = 0.35f), color.copy(alpha = 0.08f))))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = picture
        if (bitmap != null) Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(categoryIcon(category), category.label(), tint = color, modifier = Modifier.size(size * 0.55f))
    }
}

private fun thumbnail(file: File, category: Category): ImageBitmap? = runCatching {
    if (!file.isFile) return null
    val bitmap = when (category) {
        Category.IMAGE -> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            val options = BitmapFactory.Options().apply {
                inSampleSize = (maxOf(bounds.outWidth, bounds.outHeight) / 256).coerceAtLeast(1)
            }
            BitmapFactory.decodeFile(file.path, options)
        }
        Category.VIDEO -> if (Build.VERSION.SDK_INT >= 29) ThumbnailUtils.createVideoThumbnail(file, Size(256, 256), null) else null
        else -> null
    }
    bitmap?.asImageBitmap()
}.getOrNull()

@Composable
fun statusColor(status: Status, priority: Priority): Color {
    val p = LocalPalette.current
    return when (status) {
        Status.COMPLETED -> p.green
        Status.FAILED, Status.CANCELLED -> p.red
        Status.PAUSED -> p.dim
        Status.WAITING_NETWORK, Status.WAITING_RETRY, Status.SCHEDULED, Status.QUEUED -> p.yellow
        Status.ACTIVE -> when (priority) {
            Priority.HIGH -> p.cyan
            Priority.NORMAL -> p.purple
            Priority.LOW -> p.yellow
        }
    }
}

@Composable
fun StatusColor(d: Download) = statusColor(d.status, d.priority)

/** A labelled value that opens a menu. */
@Composable
fun <T> NeonDropdown(
    title: String,
    icon: ImageVector,
    value: T,
    options: List<T>,
    text: (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Column(modifier.neon().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(16.dp), tint = p.cyan)
            Spacer(Modifier.width(6.dp))
            Text(title, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.track.copy(alpha = 0.6f))
                    .clickable(enabled = enabled) { open = true }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text(value), Modifier.weight(1f), fontSize = 13.sp, maxLines = 1, color = if (enabled) p.text else p.dim)
                Icon(Icons.Rounded.KeyboardArrowDown, null, Modifier.size(18.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(text(option), color = if (option == value) p.cyan else p.text) },
                        onClick = { open = false; onSelect(option) },
                    )
                }
            }
        }
    }
}

/** A full screen with a back button, in the same theme as the rest. */
@Composable
fun Page(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxSize().background(p.background)) {
        Row(Modifier.fillMaxWidth().padding(8.dp).neon().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, tr("Back", "رجوع"), tint = p.cyan) }
            }
            Text(title, Modifier.weight(1f).padding(8.dp), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            actions()
        }
        content()
    }
}

@Composable
fun Empty(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, Modifier.size(48.dp), tint = p.purple)
        Spacer(Modifier.height(12.dp))
        Text(text, color = p.dim, textAlign = TextAlign.Center)
    }
}

@Composable
fun CountDot(count: Int) {
    val p = LocalPalette.current
    Box(Modifier.sizeIn(minWidth = 18.dp, minHeight = 18.dp).clip(CircleShape).background(p.track).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Text(count.toString(), fontSize = 10.sp)
    }
}
