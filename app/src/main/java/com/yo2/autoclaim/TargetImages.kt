package com.yo2.autoclaim

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import kotlin.math.abs

/**
 * User-uploaded target images (28 Dec 2026 order): multiple images can be
 * uploaded in Settings, synced, and then targeted on screen by template
 * matching — no app regeneration needed.
 */
object TargetImages {

    data class Match(val x: Int, val y: Int, val score: Float, val name: String)

    private class Template(val name: String, val w: Int, val h: Int, val gray: IntArray)

    private var cachedStamp = -1L
    private var templates: List<Template> = emptyList()

    fun dir(context: Context): File =
        File(context.filesDir, "target_images").apply { mkdirs() }

    fun list(context: Context): List<File> =
        dir(context).listFiles()?.filter { it.isFile }?.sortedBy { it.name } ?: emptyList()

    fun clear(context: Context) {
        list(context).forEach { it.delete() }
        cachedStamp = -1L
        templates = emptyList()
    }

    private fun load(context: Context, stamp: Long): List<Template> {
        if (stamp == cachedStamp) return templates
        val loaded = mutableListOf<Template>()
        for (file in list(context)) {
            try {
                val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: continue
                val tw = 54
                val th = (bmp.height * tw / bmp.width.coerceAtLeast(1)).coerceIn(12, 90)
                val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
                val gray = IntArray(tw * th)
                for (y in 0 until th) for (x in 0 until tw) {
                    val p = scaled.getPixel(x, y)
                    gray[y * tw + x] =
                        (((p shr 16) and 0xFF) * 3 + ((p shr 8) and 0xFF) * 6 + (p and 0xFF)) / 10
                }
                loaded.add(Template(file.name, tw, th, gray))
                if (scaled !== bmp) scaled.recycle()
                bmp.recycle()
            } catch (e: Exception) {
                // skip unreadable image
            }
        }
        templates = loaded
        cachedStamp = stamp
        return templates
    }

    /**
     * Find any synced target image on screen. Screen is downscaled to
     * width 270 and searched in steps of 4 px; score is similarity 0..1.
     */
    fun match(context: Context, screen: Bitmap, stamp: Long, threshold: Float): Match? {
        val temps = load(context, stamp)
        if (temps.isEmpty()) return null
        val sw = 270
        val sh = (screen.height * sw / screen.width.coerceAtLeast(1)).coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(screen, sw, sh, true)
        val gray = IntArray(sw * sh)
        for (y in 0 until sh) for (x in 0 until sw) {
            val p = scaled.getPixel(x, y)
            gray[y * sw + x] =
                (((p shr 16) and 0xFF) * 3 + ((p shr 8) and 0xFF) * 6 + (p and 0xFF)) / 10
        }
        if (scaled !== screen) scaled.recycle()

        var best: Match? = null
        for (t in temps) {
            if (t.w >= sw || t.h >= sh) continue
            var y = 0
            while (y <= sh - t.h) {
                var x = 0
                while (x <= sw - t.w) {
                    var diff = 0L
                    var i = 0
                    while (i < t.gray.size) {
                        val sx = x + (i % t.w)
                        val sy = y + (i / t.w)
                        diff += abs(gray[sy * sw + sx] - t.gray[i])
                        i += 3 // sample every 3rd pixel for speed
                    }
                    val samples = (t.gray.size + 2) / 3
                    val score = 1f - (diff.toFloat() / samples / 255f)
                    if (score >= threshold && (best == null || score > best.score)) {
                        best = Match(
                            x = (x + t.w / 2) * screen.width / sw,
                            y = (y + t.h / 2) * screen.height / sh,
                            score = score,
                            name = t.name
                        )
                    }
                    x += 6
                }
                y += 6
            }
        }
        return best
    }
}
