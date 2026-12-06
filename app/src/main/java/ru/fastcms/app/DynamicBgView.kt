package ru.fastcms.app

import android.content.Context
import android.graphics.*
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.sin

class DynamicBgView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var phase = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        maskFilter = BlurMaskFilter(140f, BlurMaskFilter.Blur.NORMAL)
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()

        // Тёмный базовый градиент
        paint.shader = LinearGradient(
            0f, 0f, w, h,
            Color.parseColor("#050812"),
            Color.parseColor("#0E152B"),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)

        // Движущиеся неоновые сферы
        val x1 = w * 0.3f + sin(phase) * (w * 0.2f)
        val y1 = h * 0.25f + cos(phase * 0.8f) * (h * 0.1f)
        orbPaint.color = Color.argb(120, 99, 102, 241) // Indigo
        canvas.drawCircle(x1, y1, w * 0.38f, orbPaint)

        val x2 = w * 0.75f + cos(phase * 1.1f) * (w * 0.18f)
        val y2 = h * 0.7f + sin(phase * 0.9f) * (h * 0.12f)
        orbPaint.color = Color.argb(110, 6, 182, 212) // Cyan
        canvas.drawCircle(x2, y2, w * 0.35f, orbPaint)

        val x3 = w * 0.5f + sin(phase * 1.4f) * (w * 0.22f)
        val y3 = h * 0.5f + cos(phase * 1.2f) * (h * 0.15f)
        orbPaint.color = Color.argb(75, 52, 211, 153) // Emerald
        canvas.drawCircle(x3, y3, w * 0.28f, orbPaint)

        phase += 0.025f
        postInvalidateOnAnimation()
    }
}
