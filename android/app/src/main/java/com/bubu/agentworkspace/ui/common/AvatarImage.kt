package com.bubu.agentworkspace.ui.common

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.Provider

/**
 * Custom avatar per slot (v1.2, Group C item 17; docs/03 §5).
 *
 * Shows the agent's avatar file (`files/avatars/<agent_id>.jpg`)
 * when [avatarUri] points at a readable image; otherwise falls
 * back to provider-coloured initials — no network fetch, ever.
 * The file is decoded from disk here; nothing is cached in Room.
 */
@Composable
fun AvatarImage(
    avatarUri: String?,
    name: String,
    provider: Provider,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    val bitmap = remember(avatarUri) {
        avatarUri?.let {
            runCatching {
                BitmapFactory.decodeFile(it)?.takeIf { bmp -> bmp.width > 0 }
            }.getOrNull()
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Avatar of $name",
            modifier = modifier.size(size).clip(CircleShape),
        )
    } else {
        Box(
            modifier = modifier.size(size).clip(CircleShape)
                .background(providerAvatarColor(provider)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.take(1).uppercase(),
                style = MaterialTheme.typography.headlineMedium,
                color = Color.White,
            )
        }
    }
}

/** Provider-coloured fallback (same palette as the initials avatar). */
fun providerAvatarColor(provider: Provider): Color = when (provider) {
    Provider.OPENAI -> Color(0xFF0F7B6C)
    Provider.ANTHROPIC -> Color(0xFFB3562E)
    Provider.GEMINI -> Color(0xFF2B5FD9)
    Provider.DEEPSEEK -> Color(0xFF5B4CAD)
    Provider.CUSTOM -> Color(0xFF616161)
    Provider.MUSE_WEB -> Color(0xFFC2185B)
    Provider.SUNO -> Color(0xFFE65100)
    Provider.ELEVENLABS -> Color(0xFF37474F)
    Provider.LEONARDO -> Color(0xFF7B1FA2)
    Provider.RUNWAY -> Color(0xFF00838F)
    Provider.KLING -> Color(0xFF1565C0)
    Provider.LUMA -> Color(0xFF2E7D32)
    Provider.HEYGEN -> Color(0xFFAD1457)
}
