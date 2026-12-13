package pl.ekim.fm1_flasher

import androidx.compose.ui.graphics.ImageBitmap

internal actual fun panelBitmap(frame: PanelFrame): ImageBitmap = error("No USB panel backend on iOS")
