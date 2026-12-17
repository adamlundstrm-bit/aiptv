package se.aiptv.tv.ui.components

// Tangentbordets knappkod och upprepning (motsvarar fjärrkontrollens på Android).
internal val Any.keyCode: Int get() = se.aiptv.tv.desktop.Keys.code(this)
internal val Any.repeatCount: Int get() = se.aiptv.tv.desktop.Keys.repeat(this)
