package com.kvieta.companion.usage

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File

internal object RhythmCardShare {
    fun create(context: Context, heading: String, focus: String, screen: String?): Intent {
        val directory = File(context.cacheDir, "rhythm-shares")
        check(directory.isDirectory || directory.mkdirs())
        directory.listFiles()?.filter { it.isFile && it.name.startsWith("rhythm-") &&
            System.currentTimeMillis() - it.lastModified() >= 86_400_000L }?.forEach { it.delete() }
        val output = File.createTempFile("rhythm-", ".png", directory)
        val bitmap = Bitmap.createBitmap(1200, 630, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(240, 238, 230))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(205, 211, 180) }
            canvas.drawRoundRect(48f, 48f, 1152f, 582f, 48f, 48f, paint)
            paint.color = Color.rgb(34, 35, 29)
            paint.textSize = 40f
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            canvas.drawText("Kvieta", 104f, 158f, paint)
            paint.textSize = 72f
            canvas.drawText(heading, 104f, 273f, paint)
            paint.textSize = 39f
            drawFitted(canvas, paint, focus, 381f)
            screen?.let { drawFitted(canvas, paint, it, 454f) }
            output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } catch (ex: Exception) {
            output.delete()
            throw ex
        } finally { bitmap.recycle() }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.rhythm", output)
        return Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .apply {
                clipData = ClipData.newUri(context.contentResolver, "Kvieta", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
    }

    private fun drawFitted(canvas: Canvas, paint: Paint, text: String, baseline: Float) {
        val initial = paint.textSize
        val measured = paint.measureText(text)
        if (measured > 990) paint.textSize *= 990f / measured
        canvas.drawText(text, 104f, baseline, paint)
        paint.textSize = initial
    }
}
