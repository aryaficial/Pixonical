package com.mediastudio.app.studio.color

import com.mediastudio.image.studio.DrawLayer
import com.mediastudio.image.studio.PhotoDocument
import com.mediastudio.image.studio.ShapeLayer
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.core.ColorGradient
import com.mediastudio.video.timeline.VideoProject
import com.mediastudio.image.studio.Layer

private fun MutableList<Int>.addGradient(g: ColorGradient?) {
    g?.stops?.forEach { add(it.color) }
}

private fun MutableList<Int>.addLayer(layer: Layer) {
    when (layer) {
        is TextLayer -> {
            val s = layer.style
            add(s.color)
            addGradient(s.gradient)
            s.color2?.let { add(it) }
            s.boxColor?.let { add(it) }
            if (s.outline > 0f) add(s.outlineColor)
            if (s.shadow > 0f) add(s.shadowColor)
        }
        is ShapeLayer -> {
            add(layer.color)
            addGradient(layer.gradient)
        }
        is DrawLayer -> layer.strokes.forEach { add(it.color) }
        else -> Unit
    }
}

/** Every colour used by the layers and background of a picture, opaque, most used first. */
fun PhotoDocument.usedColors(): List<Int> {
    val all = mutableListOf<Int>()
    backdrop.color?.let { all.add(it) }
    backdrop.color2?.let { all.add(it) }
    all.addGradient(backdrop.gradient)
    layers.forEach { all.addLayer(it) }
    return rank(all)
}

/** Every colour used by the text and shapes on a video, and its background. */
fun VideoProject.usedColors(): List<Int> {
    val all = mutableListOf<Int>()
    all.add(background)
    overlays.forEach { all.addLayer(it.layer) }
    return rank(all)
}

private fun rank(colors: List<Int>): List<Int> =
    colors.map { it or (0xFF shl 24) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
