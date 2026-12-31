package org.fossify.phone.helpers

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.EditText
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.fossify.phone.extensions.config
import kotlin.math.hypot

/** A short tick under the finger for everything that can be tapped in a window. */
class TouchHaptics(private val context: Context) {
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var isTap = false

    /** Has to get the touches before the views do, a click can change what is under the finger. */
    fun onTouch(root: View, event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                isTap = true
            }

            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> isTap = false
            MotionEvent.ACTION_MOVE -> if (hypot(event.x - downX, event.y - downY) > slop) isTap = false
            MotionEvent.ACTION_UP -> {
                val isLong = event.eventTime - event.downTime >= ViewConfiguration.getLongPressTimeout()
                // keys tick already when the finger comes down
                val isDone = lastTick >= event.downTime
                if (isTap && !isLong && !isDone && findClickable(root, event.x.toInt(), event.y.toInt()) != null) tick(context)
                isTap = false
            }
        }
    }

    companion object {
        private var lastTick = 0L

        fun tick(context: Context) = vibrate(context, VibrationEffect.EFFECT_TICK)

        fun click(context: Context) = vibrate(context, VibrationEffect.EFFECT_CLICK)

        // the views' own feedback is silent when touch vibration is off in the system, this has a switch of its own in the app
        private fun vibrate(context: Context, effect: Int) {
            lastTick = SystemClock.uptimeMillis()
            if (!context.config.dialpadVibration) return
            runCatching { context.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createPredefined(effect)) }
        }

        fun findClickable(view: View, x: Int, y: Int): View? {
            if (view.visibility != View.VISIBLE) return null
            val visible = Rect()
            if (!view.getGlobalVisibleRect(visible) || !visible.contains(x, y)) return null
            if (view is ViewGroup) {
                for (index in view.childCount - 1 downTo 0) findClickable(view.getChildAt(index), x, y)?.let { return it }
            }
            return view.takeIf { it.isClickable && it.isEnabled && it !is EditText }
        }
    }
}

/** Dialogs have a window of their own, so they need it too. */
class TouchSheetDialog(context: Context) : BottomSheetDialog(context) {
    private val haptics = TouchHaptics(context)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // the empty space around a sheet only closes it
        window?.decorView?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)?.let { haptics.onTouch(it, event) }
        return super.dispatchTouchEvent(event)
    }
}
