package vicent.Bellver.sshmusic.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

/**
 * Redueix les caràtules grans abans de ficar-les a les metadades de Media3. Així la llista
 * de reproducció no supera el límit de mida del Binder quan es passen moltes pistes.
 */
fun compressCoverArtwork(data: ByteArray, maxDimension: Int = 512): ByteArray {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    val width = bounds.outWidth
    val height = bounds.outHeight
    if (width <= 0 || height <= 0) return data
    if (maxOf(width, height) <= maxDimension && data.size <= 200 * 1024) return data

    var sampleSize = 1
    while (maxOf(width, height) / (sampleSize * 2) >= maxDimension) {
        sampleSize *= 2
    }
    val decoded = BitmapFactory.decodeByteArray(
        data,
        0,
        data.size,
        BitmapFactory.Options().apply { inSampleSize = sampleSize }
    ) ?: return data

    val scale = maxDimension.toFloat() / maxOf(decoded.width, decoded.height)
    val bitmap = if (scale < 1f) {
        Bitmap.createScaledBitmap(
            decoded,
            (decoded.width * scale).toInt().coerceAtLeast(1),
            (decoded.height * scale).toInt().coerceAtLeast(1),
            true
        )
    } else {
        decoded
    }
    val out = ByteArrayOutputStream()
    val compressed = bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
    if (bitmap !== decoded) bitmap.recycle()
    decoded.recycle()
    return if (compressed && out.size() > 0) out.toByteArray() else data
}
