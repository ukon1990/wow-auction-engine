package net.jonasmf.tradewright.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import java.util.concurrent.CompletableFuture

/** A question for [ConfirmDialog]; [answer] completes with the user's choice. */
class ConfirmRequest(
    val message: String,
    val confirmLabel: String,
) {
    val answer = CompletableFuture<Boolean>()
}

// Ethereal Arcana tokens (frontend/Design.md), as in the site's confirm dialog.
private val surface = Color(0xFF2E291F)
private val surfaceHighest = Color(0xFF393429)
private val onSurface = Color(0xFFEBE1D1)
private val primary = Color(0xFFFFD773)
private val onPrimary = Color(0xFF3E2E00)
private val border = BorderStroke(1.dp, Color.White.copy(alpha = 0.1f))
private val shape = RoundedCornerShape(6.dp)

/** The app's own confirm dialog, looking like the site's: Cancel, Escape and closing the window answer no. */
@Composable
fun ConfirmDialog(request: ConfirmRequest) {
    DialogWindow(
        onCloseRequest = { request.answer.complete(false) },
        // Sized to the content, whose width is fixed so the message wraps before the window is measured.
        state = rememberDialogState(width = Dp.Unspecified, height = Dp.Unspecified),
        title = "Tradewright",
        resizable = false,
        onPreviewKeyEvent = {
            (it.key == Key.Escape && it.type == KeyEventType.KeyDown).also { escape -> if (escape) request.answer.complete(false) }
        },
    ) {
        // Cancel has focus, as in the site's dialog (Enter or Space answers).
        val cancelFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) { cancelFocus.requestFocus() }
        // The window's own background shows while it is still being sized to the content: paint it too.
        SideEffect { window.background = java.awt.Color(surface.toArgb(), true) }
        Column(
            Modifier.width(448.dp).background(surface).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Text(request.message, color = onSurface, fontSize = 15.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                Button(
                    onClick = { request.answer.complete(false) },
                    modifier = Modifier.focusRequester(cancelFocus),
                    shape = shape,
                    border = border,
                    colors = ButtonDefaults.buttonColors(containerColor = surfaceHighest, contentColor = onSurface),
                ) { Text("Cancel", fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = { request.answer.complete(true) },
                    shape = shape,
                    colors = ButtonDefaults.buttonColors(containerColor = primary, contentColor = onPrimary),
                ) { Text(request.confirmLabel, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}
