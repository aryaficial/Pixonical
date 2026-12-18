package com.mediastudio.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.mediastudio.app.R

/**
 * Each operation has one colour wherever its icon appears. All are dark enough for a white glyph.
 * Generated together with the icons.
 */
object ToolColors {
    private val NEUTRAL = Color(0xFF5D6D82)

    fun of(@DrawableRes icon: Int): Color = when (icon) {
        R.drawable.ic_t_convert, R.drawable.ic_t_replace, R.drawable.ic_t_extract, R.drawable.ic_t_saturation, R.drawable.ic_t_vibrance, R.drawable.ic_t_hue -> Color(0xFF0E9AA0)
        R.drawable.ic_t_video, R.drawable.ic_t_cutout, R.drawable.ic_t_mask, R.drawable.ic_t_timeline, R.drawable.ic_t_videocompress, R.drawable.ic_t_videoresize -> Color(0xFF0F9684)
        R.drawable.ic_t_frames, R.drawable.ic_t_gif, R.drawable.ic_t_gifvideo, R.drawable.ic_t_keep -> Color(0xFF1D8F50)
        R.drawable.ic_t_resize, R.drawable.ic_t_crop, R.drawable.ic_t_perspective, R.drawable.ic_t_ratio, R.drawable.ic_t_freecrop, R.drawable.ic_t_square, R.drawable.ic_t_portrait, R.drawable.ic_t_landscape, R.drawable.ic_t_original, R.drawable.ic_t_straighten, R.drawable.ic_t_stretch, R.drawable.ic_t_customsize -> Color(0xFF2F6BE4)
        R.drawable.ic_t_batch, R.drawable.ic_t_compare, R.drawable.ic_t_export, R.drawable.ic_t_camera, R.drawable.ic_t_zoom, R.drawable.ic_t_duration, R.drawable.ic_t_hold, R.drawable.ic_t_switchcam, R.drawable.ic_t_timer, R.drawable.ic_t_gridlines, R.drawable.ic_t_folder, R.drawable.ic_t_save, R.drawable.ic_t_share -> Color(0xFF47758F)
        R.drawable.ic_t_rotate, R.drawable.ic_t_rotateleft, R.drawable.ic_t_layers, R.drawable.ic_t_flip, R.drawable.ic_t_opacity, R.drawable.ic_t_overlay, R.drawable.ic_t_move, R.drawable.ic_t_flipv, R.drawable.ic_t_reorder, R.drawable.ic_t_sort -> Color(0xFF4E58CF)
        R.drawable.ic_t_plus, R.drawable.ic_t_copy -> Color(0xFF5C8A16)
        R.drawable.ic_t_motion, R.drawable.ic_t_vhs, R.drawable.ic_t_ascii, R.drawable.ic_t_pixel, R.drawable.ic_t_dither, R.drawable.ic_t_redact, R.drawable.ic_t_effects, R.drawable.ic_t_transition, R.drawable.ic_t_animate, R.drawable.ic_t_vignette, R.drawable.ic_t_blur, R.drawable.ic_t_pixelate -> Color(0xFF7656D6)
        R.drawable.ic_t_beat, R.drawable.ic_t_tap, R.drawable.ic_t_audio, R.drawable.ic_t_toaudio, R.drawable.ic_t_mute, R.drawable.ic_t_denoise, R.drawable.ic_t_audiovideo, R.drawable.ic_t_volume, R.drawable.ic_t_visual, R.drawable.ic_t_fade, R.drawable.ic_t_mic, R.drawable.ic_t_music, R.drawable.ic_t_fadein, R.drawable.ic_t_fadeout, R.drawable.ic_t_volumeup, R.drawable.ic_t_wave, R.drawable.ic_t_gap, R.drawable.ic_t_audioconvert -> Color(0xFF9150D0)
        R.drawable.ic_t_trim, R.drawable.ic_t_merge, R.drawable.ic_t_reverse, R.drawable.ic_t_split, R.drawable.ic_t_scissors, R.drawable.ic_t_cut -> Color(0xFFA35F35)
        R.drawable.ic_t_sticker, R.drawable.ic_t_flash, R.drawable.ic_t_flashoff, R.drawable.ic_t_flashauto, R.drawable.ic_t_star -> Color(0xFFA98500)
        R.drawable.ic_t_adjust, R.drawable.ic_t_brightness, R.drawable.ic_t_contrast, R.drawable.ic_t_exposure, R.drawable.ic_t_highlights, R.drawable.ic_t_sharpness, R.drawable.ic_t_grain -> Color(0xFFB97A00)
        R.drawable.ic_t_text, R.drawable.ic_t_draw, R.drawable.ic_t_filters, R.drawable.ic_t_background, R.drawable.ic_t_palette -> Color(0xFF2F6BE4)
        R.drawable.ic_t_eyedropper, R.drawable.ic_t_image, R.drawable.ic_t_temperature, R.drawable.ic_t_tint, R.drawable.ic_t_addphoto, R.drawable.ic_t_heart, R.drawable.ic_t_canvas, R.drawable.ic_t_gallery -> Color(0xFF3578C8)
        R.drawable.ic_t_compress, R.drawable.ic_t_fps, R.drawable.ic_t_speed, R.drawable.ic_t_strength -> Color(0xFFDD6B14)
        R.drawable.ic_t_pdf, R.drawable.ic_t_imagespdf, R.drawable.ic_t_pdfimages, R.drawable.ic_t_pdfmerge, R.drawable.ic_t_trash, R.drawable.ic_t_deletepage, R.drawable.ic_t_extractpage, R.drawable.ic_t_copypage, R.drawable.ic_t_splitpdf -> Color(0xFFDE4B36)
        else -> NEUTRAL
    }
}
