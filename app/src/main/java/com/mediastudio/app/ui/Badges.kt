package com.mediastudio.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** An operation's icon, white on its own colour. [selected] adds the brand ring. */
@Composable
fun IconBadge(@DrawableRes icon: Int, size: Int = 44, enabled: Boolean = true, selected: Boolean = false) {
    Box(
        Modifier.size((size + 6).dp)
            .border(2.dp, if (selected) Ui.Accent else Color.Transparent, CircleShape)
            .padding(3.dp).clip(CircleShape)
            .background(if (enabled) ToolColors.of(icon) else Ui.Raised),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, size = size * 54 / 100, color = if (enabled) Color.White else Ui.Muted)
    }
}

/**
 * An icon for the editing screens: a plain single-colour symbol of one stroke weight, with no
 * coloured background. Only a selected or important state uses the accent colour.
 */
@Composable
fun EditorIcon(@DrawableRes icon: Int, size: Int = 26, enabled: Boolean = true, selected: Boolean = false) {
    Box(Modifier.size((size + 10).dp), contentAlignment = Alignment.Center) {
        Icon(icon, null, size = size, color = when {
            !enabled -> Ui.Line
            selected -> Ui.Accent
            else -> Ui.Text
        })
    }
}

/** A scrolling line of choices, each a picture with its name underneath. */
@Composable
fun <T> ChoiceTiles(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    picture: @Composable (T, Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { option ->
            val chosen = option == selected
            Column(
                Modifier.widthIn(min = 62.dp).clip(Ui.Corner)
                    .clickable(role = Role.Button) { onSelect(option) }.padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                picture(option, chosen)
                Label(label(option), size = 11, bold = chosen, color = if (chosen) Ui.Accent else Ui.Muted, maxLines = 1)
            }
        }
    }
}

/** An outline with the proportions [width] to [height]. */
@Composable
fun RatioShape(width: Float, height: Float, selected: Boolean) {
    val long = maxOf(width, height)
    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size((32f * width / long).dp, (32f * height / long).dp)
                .background(if (selected) Ui.AccentSoft else Ui.Raised, RoundedCornerShape(4.dp))
                .border(2.dp, if (selected) Ui.Accent else Ui.Muted, RoundedCornerShape(4.dp)),
        )
    }
}
