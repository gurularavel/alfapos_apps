package app.alfapos.shared.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.net.Money

/* Ofisiant və sahib tətbiqlərinin ortaq parçaları: rənglər (kassanın Palette-i), başlıq, düymələr, mesaj zolağı. */

internal object Palette {
    val Brand50 = Color(0xFFF0F7EE)
    val Brand100 = Color(0xFFDCEFD6)
    val Brand500 = Color(0xFF4F9A3F)
    val Brand600 = Color(0xFF3D7C30)
    val Brand700 = Color(0xFF326228)
    val Ink = Color(0xFF1F2A1D)
    val Zinc50 = Color(0xFFFAFAFA)
    val Zinc100 = Color(0xFFF4F4F5)
    val Zinc200 = Color(0xFFE4E4E7)
    val Zinc400 = Color(0xFFA1A1AA)
    val Zinc500 = Color(0xFF71717A)
    val Zinc700 = Color(0xFF3F3F46)
    val Red50 = Color(0xFFFEF2F2)
    val Red600 = Color(0xFFDC2626)
    val Pink300 = Color(0xFFFCA5A5)
    val Amber50 = Color(0xFFFFFBEB)
    val Amber700 = Color(0xFFB45309)
    val Page = Color(0xFFF6F7F5)
}

internal fun money(cents: Long): String = Money.format(cents) + " ₼"

/** Telefon başlığı (kassanın PhoneHeader-i): geri, ad, alt sətir, sağda düymələr. */
@Composable
internal fun PhoneHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).background(Color.White).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) PhoneIcon(Icons.AutoMirrored.Filled.ArrowBack, "Geri", onClick = onBack) else Box(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Palette.Ink)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = Palette.Zinc500, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun PhoneIcon(icon: ImageVector, label: String, tint: Color = Palette.Zinc700, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint) }
}

@Composable
internal fun PrimaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Palette.Brand500), contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    ) {
        if (icon != null) Icon(icon, null, modifier = Modifier.padding(end = 8.dp))
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun SecondaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 56.dp), shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (danger) Palette.Red600.copy(alpha = 0.4f) else Palette.Zinc200),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = if (danger) Palette.Red600 else Palette.Ink),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        if (icon != null) Icon(icon, null, tint = if (danger) Palette.Red600 else Palette.Brand600, modifier = Modifier.padding(end = 6.dp))
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun Chip(text: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp)).background(if (active) Palette.Brand500 else Color.White)
            .border(1.dp, if (active) Palette.Brand500 else Palette.Zinc200, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (active) Color.White else Palette.Zinc700, maxLines = 1)
    }
}

/** Ekranın yuxarısındakı mesaj: xəta qırmızı, uğur yaşıl. `onDismiss` varsa toxunanda bağlanır. */
@Composable
internal fun Banner(text: String, error: Boolean, tag: String = if (error) "error" else "notice", onDismiss: (() -> Unit)? = null) {
    Text(
        text, color = if (error) Palette.Red600 else Palette.Brand700, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(12.dp))
            .background(if (error) Palette.Red50 else Palette.Brand50)
            .let { if (onDismiss != null) it.clickable(onClickLabel = "Bağla", onClick = onDismiss) else it }.padding(12.dp).testTag(tag),
    )
}
