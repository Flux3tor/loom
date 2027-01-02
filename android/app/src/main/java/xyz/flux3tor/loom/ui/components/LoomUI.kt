package xyz.flux3tor.loom.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xyz.flux3tor.loom.R
import xyz.flux3tor.loom.ui.theme.*

@Composable
internal fun PageHeading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(title, fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp, color = Foreground)
        subtitle?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
internal fun SectionLabel(title: String) {
    Text(title, style = MaterialTheme.typography.labelMedium, color = Muted)
}

@Composable
internal fun LoomCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier.fillMaxWidth().background(Surface, RoundedCornerShape(18.dp))
            .border(1.dp, Border, RoundedCornerShape(18.dp)),
        content = content
    )
}

@Composable
internal fun IconTile(@DrawableRes icon: Int, modifier: Modifier = Modifier, size: Int = 42) {
    Box(
        modifier.size(size.dp).background(ElevatedSurface, RoundedCornerShape(11.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = Foreground, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun LoomDivider() {
    HorizontalDivider(color = Border, modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
internal fun LoomSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, label: String) {
    Switch(
        checked = checked, onCheckedChange = onCheckedChange,
        modifier = Modifier.semantics { contentDescription = label },
        colors = SwitchDefaults.colors(
            checkedThumbColor = Background, checkedTrackColor = Foreground,
            checkedBorderColor = Foreground, uncheckedThumbColor = Muted,
            uncheckedTrackColor = ElevatedSurface, uncheckedBorderColor = Border
        ),
        thumbContent = if (checked) {
            { Icon(painterResource(R.drawable.ic_check), contentDescription = null,
                tint = Foreground, modifier = Modifier.size(13.dp)) }
        } else null
    )
}

@Composable
internal fun StatusPill(text: String, active: Boolean) {
    val dot by animateColorAsState(if (active) Foreground else Muted, label = "connection")
    Row(
        Modifier.background(ElevatedSurface, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(6.dp).background(dot, RoundedCornerShape(50)))
        Text(text, fontSize = 11.sp, lineHeight = 14.sp, color = if (active) Foreground else Muted)
    }
}

@Composable
internal fun PrimaryAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                           @DrawableRes icon: Int? = null) {
    Button(
        onClick = onClick, enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Foreground, contentColor = Background,
            disabledContainerColor = ElevatedSurface, disabledContentColor = Muted)
    ) {
        icon?.let {
            Icon(painterResource(it), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun SettingRow(
    @DrawableRes icon: Int, title: String, subtitle: String? = null,
    onClick: (() -> Unit)? = null, trailing: (@Composable () -> Unit)? = null
) {
    val row = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
    Row(
        modifier = (if (onClick != null) row.clickable(onClick = onClick) else row)
            .padding(horizontal = 14.dp, vertical = 12.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        IconTile(icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Foreground)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Muted) }
        }
        if (trailing != null) trailing()
        else if (onClick != null) Icon(painterResource(R.drawable.ic_chevron), null, tint = Muted, modifier = Modifier.size(19.dp))
    }
}

@Composable
internal fun EmptyState(@DrawableRes icon: Int, title: String, description: String,
                        action: (@Composable () -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        IconTile(icon, size = 52)
        Text(title, color = Foreground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(description, color = Muted, style = MaterialTheme.typography.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        action?.invoke()
    }
}
