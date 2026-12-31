package org.fossify.phone.views

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.adjustForContrast
import org.fossify.phone.R
import org.fossify.phone.models.Skin

/** A small drawing of the phone tab in the colours of a skin. Two skins are split diagonally (day and night). */
class SkinPreview(context: Context, private val skins: List<Skin>, private val isPicked: Boolean, private val ring: Int) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val clip = Path()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(width, (width * 1.35f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val inset = 5 * density
        val radius = 14 * density
        box.set(inset, inset, width - inset, height - inset)
        clip.reset()
        clip.addRoundRect(box, radius, radius, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        drawPhone(canvas, skins.first())
        if (skins.size > 1) {
            val half = Path().apply {
                moveTo(box.right, box.top)
                lineTo(box.right, box.bottom)
                lineTo(box.left, box.bottom)
                close()
            }
            canvas.clipPath(half)
            drawPhone(canvas, skins[1])
        }
        canvas.restore()

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (if (isPicked) 2.5f else 1f) * density
        paint.color = if (isPicked) ring else ring.adjustAlpha(0.3f)
        canvas.drawRoundRect(box, radius, radius, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawPhone(canvas: Canvas, skin: Skin) {
        canvas.drawColor(skin.background)
        val unit = box.width() / 20
        for (row in 0..2) {
            val top = box.top + unit * (2 + row * 4.6f)
            paint.color = AVATARS[row]
            canvas.drawRoundRect(box.left + unit * 1.6f, top, box.left + unit * 5f, top + unit * 3.4f, unit * 0.8f, unit * 0.8f, paint)
            paint.color = skin.text
            bar(canvas, box.left + unit * 6.2f, top + unit * 0.9f, unit * (7f - row), unit)
            paint.color = skin.text.adjustAlpha(0.5f)
            bar(canvas, box.left + unit * 6.2f, top + unit * 2.5f, unit * 5f, unit * 0.8f)
            bar(canvas, box.right - unit * 4.2f, top + unit * 0.9f, unit * 2.4f, unit * 0.8f)
        }

        val panelTop = box.top + unit * 16f
        paint.color = skin.text.adjustAlpha(0.18f)
        canvas.drawRect(box.left, panelTop, box.right, panelTop + density, paint)
        paint.color = skin.text.adjustAlpha(0.85f)
        for (row in 0..1) for (column in 0..2) {
            canvas.drawCircle(box.left + unit * (4 + column * 6), panelTop + unit * (2.2f + row * 2.6f), unit * 0.55f, paint)
        }
        paint.color = context.getColor(R.color.call_green).adjustForContrast(skin.background, 3.0)
        canvas.drawCircle(box.centerX(), panelTop + unit * 8f, unit * 1.3f, paint)
    }

    private fun bar(canvas: Canvas, x: Float, y: Float, length: Float, thickness: Float) {
        canvas.drawRoundRect(x, y - thickness / 2, x + length, y + thickness / 2, thickness / 2, thickness / 2, paint)
    }

    companion object {
        private val AVATARS = intArrayOf(0xFF77705F.toInt(), 0xFF6E6259.toInt(), 0xFF7A6F66.toInt())
    }
}
