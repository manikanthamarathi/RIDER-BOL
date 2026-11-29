package com.example.ui.components

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class DeliveryAppBrandStyle(
    val brandKey: String,
    val primaryColor: Color,
    val secondaryColor: Color,
    val contentColor: Color,
    val badgeText: String
) {
    companion object {
        fun resolve(appName: String, packageName: String = ""): DeliveryAppBrandStyle {
            val probe = "${appName.lowercase()} ${packageName.lowercase()}"
            return when {
                "zomato" in probe -> DeliveryAppBrandStyle(
                    brandKey = "zomato",
                    primaryColor = Color(0xFFE23744),
                    secondaryColor = Color(0xFFB91C1C),
                    contentColor = Color.White,
                    badgeText = "Z"
                )
                "swiggy" in probe -> DeliveryAppBrandStyle(
                    brandKey = "swiggy",
                    primaryColor = Color(0xFFFC8019),
                    secondaryColor = Color(0xFFEA580C),
                    contentColor = Color.White,
                    badgeText = "S"
                )
                "blinkit" in probe || "grofers" in probe -> DeliveryAppBrandStyle(
                    brandKey = "blinkit",
                    primaryColor = Color(0xFFF8CB46),
                    secondaryColor = Color(0xFFEAB308),
                    contentColor = Color(0xFF1F1A08),
                    badgeText = "B"
                )
                "zepto" in probe -> DeliveryAppBrandStyle(
                    brandKey = "zepto",
                    primaryColor = Color(0xFF6D28D9),
                    secondaryColor = Color(0xFF4C1D95),
                    contentColor = Color.White,
                    badgeText = "Zp"
                )
                "loadshare" in probe -> DeliveryAppBrandStyle(
                    brandKey = "loadshare",
                    primaryColor = Color(0xFF0C831F),
                    secondaryColor = Color(0xFF065F46),
                    contentColor = Color.White,
                    badgeText = "LS"
                )
                "porter" in probe -> DeliveryAppBrandStyle(
                    brandKey = "porter",
                    primaryColor = Color(0xFF2563EB),
                    secondaryColor = Color(0xFF1D4ED8),
                    contentColor = Color.White,
                    badgeText = "P"
                )
                "rapido" in probe -> DeliveryAppBrandStyle(
                    brandKey = "rapido",
                    primaryColor = Color(0xFFFACC15),
                    secondaryColor = Color(0xFFD97706),
                    contentColor = Color(0xFF1F1A08),
                    badgeText = "R"
                )
                "swish" in probe -> DeliveryAppBrandStyle(
                    brandKey = "swish",
                    primaryColor = Color(0xFFEC4899),
                    secondaryColor = Color(0xFFBE185D),
                    contentColor = Color.White,
                    badgeText = "Sw"
                )
                "deliveroo" in probe -> DeliveryAppBrandStyle(
                    brandKey = "deliveroo",
                    primaryColor = Color(0xFF00CCBC),
                    secondaryColor = Color(0xFF0D9488),
                    contentColor = Color(0xFF042F2E),
                    badgeText = "D"
                )
                "ola" in probe -> DeliveryAppBrandStyle(
                    brandKey = "ola",
                    primaryColor = Color(0xFF84CC16),
                    secondaryColor = Color(0xFF4D7C0F),
                    contentColor = Color(0xFF1A2E05),
                    badgeText = "O"
                )
                "uber" in probe -> DeliveryAppBrandStyle(
                    brandKey = "uber",
                    primaryColor = Color(0xFF18181B),
                    secondaryColor = Color(0xFF3F3F46),
                    contentColor = Color.White,
                    badgeText = "U"
                )
                "choice" in probe -> DeliveryAppBrandStyle(
                    brandKey = "choice",
                    primaryColor = Color(0xFF0EA5E9),
                    secondaryColor = Color(0xFF0369A1),
                    contentColor = Color.White,
                    badgeText = "C"
                )
                else -> {
                    val initials = appName.trim()
                        .split(Regex("\\s+"))
                        .filter { it.isNotBlank() }
                        .take(2)
                        .joinToString("") { it.first().uppercaseChar().toString() }
                        .ifBlank { "A" }
                    DeliveryAppBrandStyle(
                        brandKey = "custom",
                        primaryColor = Color(0xFF0B8A24),
                        secondaryColor = Color(0xFF047857),
                        contentColor = Color.White,
                        badgeText = initials
                    )
                }
            }
        }
    }
}

private fun loadAppIconBitmap(
    packageManager: PackageManager,
    packageName: String,
    targetPx: Int = 96
): ImageBitmap? {
    if (packageName.isBlank()) return null
    val drawable = runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()
        ?: return null
    return runCatching { drawableToBitmap(drawable, targetPx).asImageBitmap() }.getOrNull()
}

private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null && !drawable.bitmap.isRecycled) {
        return drawable.bitmap
    }
    val w = drawable.intrinsicWidth.takeIf { it in 1..256 } ?: sizePx
    val h = drawable.intrinsicHeight.takeIf { it in 1..256 } ?: sizePx
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

/**
 * Displays the real Android launcher icon for any selected/installed delivery app via
 * [PackageManager.getApplicationIcon], gracefully falling back to a crisp brand-colored
 * squircle emblem when the app is not installed on the current device.
 */
@Composable
fun DeliveryAppIconBadge(
    appName: String,
    packageName: String = "",
    size: Dp = 28.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val installedBitmap = remember(packageName) {
        loadAppIconBitmap(context.packageManager, packageName)
    }
    val brandStyle = remember(appName, packageName) {
        DeliveryAppBrandStyle.resolve(appName, packageName)
    }
    val corner = (size * 0.28f).coerceAtLeast(6.dp)
    val shape = RoundedCornerShape(corner)

    if (installedBitmap != null) {
        Surface(
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 1.dp,
            modifier = modifier
                .size(size)
                .testTag("delivery_app_icon_${brandStyle.brandKey}")
        ) {
            Image(
                bitmap = installedBitmap,
                contentDescription = "$appName app icon",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
            )
        }
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(brandStyle.primaryColor, brandStyle.secondaryColor)
                    )
                )
                .testTag("delivery_app_icon_${brandStyle.brandKey}"),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = brandStyle.badgeText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = (size.value * 0.42f).coerceIn(10f, 18f).sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = brandStyle.contentColor,
                maxLines = 1
            )
        }
    }
}
