package androidx.compose.ui.graphics

import se.aiptv.tv.data.QrImage

/** QR-koden som bild (motsvarar Android-bitmappens asImageBitmap). */
fun QrImage.asImageBitmap(): ImageBitmap {
    val img = java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_ARGB)
    img.setRGB(0, 0, size, size, argb, 0, size)
    return img.toComposeImageBitmap()
}
