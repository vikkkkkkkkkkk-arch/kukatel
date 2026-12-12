package sk.kukatel.tv.ui

import android.graphics.Bitmap
import android.graphics.Color as AColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** Black-on-white QR code (white quiet zone included), cached per [text]. */
@Composable
fun rememberQr(text: String): ImageBitmap = remember(text) {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 400, 400)
    val bmp = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
    for (x in 0 until m.width) for (y in 0 until m.height) {
        bmp.setPixel(x, y, if (m[x, y]) AColor.BLACK else AColor.WHITE)
    }
    bmp.asImageBitmap()
}
