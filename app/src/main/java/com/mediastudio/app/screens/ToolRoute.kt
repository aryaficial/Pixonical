package com.mediastudio.app.screens

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.Tool
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.ToolScreen

/** Connects each tool to its settings. */
@Composable
fun ToolRoute(tool: Tool, onBack: () -> Unit) {
    val model: ToolModel = viewModel()
    ToolScreen(tool, model, onBack) { files ->
        val file = files.first()
        when (tool) {
            Tool.BACKGROUND -> backgroundTool(model, files)
            Tool.IMAGE_COMPRESS -> imageCompress(model, file)
            Tool.IMAGE_CONVERT -> imageConvert(model, file)
            Tool.IMAGE_METADATA -> imageMetadata(model, files)
            Tool.VIDEO_COMPRESS -> videoCompress(model, files)
            Tool.VIDEO_TO_AUDIO -> audioConvert(model, files)
            Tool.VIDEO_FPS -> videoFrameRate(model, files)
            Tool.VIDEO_FRAMES -> videoFrames(model, file)
            Tool.GIF_MAKER -> gifMaker(model, files)
            Tool.GIF_TO_VIDEO -> gifToVideo(model, file)
            Tool.AUDIO_CONVERT -> audioConvert(model, files)
        }
    }
}
