package de.quantum.autoverkauf.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Shapes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.quantum.autoverkauf.photo.loadBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

val BrandBlue = Color(0xFF1565C0)
val BrandTeal = Color(0xFF00897B)
val BrandAmber = Color(0xFFFFB300)
val BrandGradient = Brush.linearGradient(listOf(Color(0xFF0D47A1), BrandBlue, BrandTeal))

private val LightColors = lightColorScheme(
    primary = BrandBlue, onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E6FF), onPrimaryContainer = Color(0xFF07285A),
    secondary = BrandTeal, onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCEFE9), onSecondaryContainer = Color(0xFF00382F),
    tertiary = BrandAmber, onTertiary = Color(0xFF3A2A00),
    background = Color(0xFFF3F6FB), surface = Color(0xFFF3F6FB),
    surfaceVariant = Color(0xFFE2E8F2), onSurfaceVariant = Color(0xFF475266),
    surfaceContainerLow = Color(0xFFFFFFFF), surfaceContainer = Color(0xFFFFFFFF),
    outline = Color(0xFFB4BDCC)
)
private val DarkColors = darkColorScheme(
    primary = Color(0xFF9CC4FF), onPrimary = Color(0xFF00305F),
    primaryContainer = Color(0xFF15427A), onPrimaryContainer = Color(0xFFD8E6FF),
    secondary = Color(0xFF6FD7C5), onSecondary = Color(0xFF003830),
    tertiary = BrandAmber,
    background = Color(0xFF0D131E), surface = Color(0xFF0D131E),
    surfaceVariant = Color(0xFF2A3342), onSurfaceVariant = Color(0xFFBAC4D6),
    surfaceContainerLow = Color(0xFF161E2C), surfaceContainer = Color(0xFF1A2333),
    outline = Color(0xFF4B5567)
)
private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp), medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp)
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        shapes = AppShapes,
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                    }
                },
                actions = actions
            )
        },
        bottomBar = bottomBar,
        content = content
    )
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    step: Int? = null,
    done: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    ElevatedCard(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp)
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (step != null) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape)
                            .background(if (done) BrandTeal else MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (done) "✓" else "$step", color = Color.White, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.labelLarge)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

/** Kleine Info-Pille (z. B. „EZ 05/2017“). */
@Composable
fun Pill(text: String, onGradient: Boolean = false) {
    Text(
        text,
        color = if (onGradient) Color.White else MaterialTheme.colorScheme.onPrimaryContainer,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier.clip(RoundedCornerShape(50))
            .background(if (onGradient) Color.White.copy(alpha = 0.18f) else MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}

@Composable
fun Thumb(file: File, version: Int, size: Dp, maxPx: Int = 256) {
    val bmp by produceState<ImageBitmap?>(null, file, version) {
        value = withContext(Dispatchers.IO) { loadBitmap(file, maxPx)?.asImageBitmap() }
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
