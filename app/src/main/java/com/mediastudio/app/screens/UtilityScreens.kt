package com.mediastudio.app.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.mediastudio.app.Tool
import com.mediastudio.app.ui.Action
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.CompareView
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.ScreenFrame
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.perFile
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.InfoSection
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import kotlinx.coroutines.CancellationException

private class Report(val sections: List<InfoSection>? = null, val problem: String? = null)

@Composable
fun InfoRows(section: InfoSection) {
    Label(section.title, size = 13, bold = true)
    SelectionContainer {
        androidx.compose.foundation.layout.Column {
            section.rows.forEach { (name, value) ->
                Row(Modifier.fillMaxWidth()) {
                    Label(name, Modifier.weight(0.4f), size = 13, color = Ui.Muted)
                    Label(value, Modifier.weight(0.6f), size = 13)
                }
            }
        }
    }
}

@Composable
private fun describeUri(text: String): Pair<SourceFile?, String?> {
    val context = LocalContext.current
    val result by produceState<Pair<SourceFile?, String?>>(null to null, text) {
        value = null to null
        if (text.isEmpty()) return@produceState
        value = try {
            SourceFiles.describe(context, Uri.parse(text)) to null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            null to Errors.describe(e)
        }
    }
    return result
}
