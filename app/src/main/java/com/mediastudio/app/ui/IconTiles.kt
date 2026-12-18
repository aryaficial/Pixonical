package com.mediastudio.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.mediastudio.image.collage.CellShape
import com.mediastudio.image.collage.CellShapes

/** A 44 dp tile with one icon; the chosen tile is filled. Used inside [ChoiceTiles]. */
@Composable
fun IconPicture(@DrawableRes icon: Int, selected: Boolean) {
    Box(
        Modifier.size(46.dp).background(if (selected) Ui.AccentSoft else Ui.Raised, RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 0.dp, if (selected) Ui.Accent else Color.Transparent, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, size = 24, color = if (selected) Ui.Accent else Ui.Text) }
}

/** The outline of a picture cell, drawn small, for choosing a shape. */
@Composable
fun ShapeGlyph(shape: CellShape, selected: Boolean) {
    Box(
        Modifier.size(46.dp).background(if (selected) Ui.AccentSoft else Ui.Raised, RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 0.dp, if (selected) Ui.Accent else Color.Transparent, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val line = if (selected) Ui.Accent else Ui.Text
        Canvas(Modifier.size(26.dp)) {
            val r = android.graphics.RectF(0f, 0f, size.width, size.height)
            val inset = size.width * 0.04f
            r.inset(inset, inset)
            drawPath(CellShapes.path(shape, r, size.width * 0.18f).asComposePath(), line, style = Stroke(1.8.dp.toPx()))
        }
    }
}
