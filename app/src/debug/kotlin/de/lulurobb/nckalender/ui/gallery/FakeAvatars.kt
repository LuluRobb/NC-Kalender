package de.lulurobb.nckalender.ui.gallery

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import de.lulurobb.nckalender.model.account.AccountAvatar
import java.io.File

/**
 * Sample profile pictures of the gallery (KO-12): small synthetic PNGs (256 x 256, a gradient with a simple person shape) that are drawn
 * at runtime into the cache directory, so no image asset is bundled. The accounts 1 and 2 of [FakeData.accountItems] get a picture,
 * account 3 has none and shows its initials on the palette colour.
 */
internal object FakeAvatars {

    private const val SIZE = 256

    /** The pictures of the accounts 1 and 2 as the platform would report them; the files are (re)written on every call. */
    fun samples(context: Context): Map<Int, AccountAvatar> {
        val dir = File(context.cacheDir, "gallery-avatars").apply { mkdirs() }
        return mapOf(
            1 to write(File(dir, "a1.png"), 1, top = 0xFF7FB3E6.toInt(), bottom = 0xFFE9F2FB.toInt(), person = 0xFF2E5E8C.toInt()),
            2 to write(File(dir, "a2.png"), 2, top = 0xFFF2B36B.toInt(), bottom = 0xFFFBE6C8.toInt(), person = 0xFF8C4A2E.toInt()),
        )
    }

    private fun write(file: File, key: Int, top: Int, bottom: Int, person: Int): AccountAvatar {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, SIZE.toFloat(), top, bottom, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, SIZE.toFloat(), SIZE.toFloat(), paint)
        paint.shader = null
        paint.color = person
        canvas.drawCircle(SIZE / 2f, SIZE * 0.40f, SIZE * 0.19f, paint)
        canvas.drawOval(RectF(SIZE * 0.14f, SIZE * 0.66f, SIZE * 0.86f, SIZE * 1.3f), paint)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return AccountAvatar(key, file.absolutePath, version = 1)
    }
}

/** The sample pictures of [FakeAvatars], written once per scenario. */
@Composable
internal fun rememberSampleAvatars(): Map<Int, AccountAvatar> {
    val context = LocalContext.current.applicationContext
    return remember { FakeAvatars.samples(context) }
}
