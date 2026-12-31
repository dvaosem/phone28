package org.fossify.phone.helpers

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.RecyclerView
import org.fossify.commons.extensions.getPhoneFont
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.extensions.areMultipleSIMsAvailable
import org.fossify.phone.extensions.config
import org.fossify.phone.extensions.forSimCount
import org.fossify.phone.extensions.getAvailableSIMCardLabels
import org.fossify.phone.extensions.runQuickAction
import org.fossify.phone.models.ActionTarget
import org.fossify.phone.models.QuickAction
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign

/**
 * Swipe a row right or left to run an action. The row follows the finger, shows what will happen
 * and always slides back, nothing is removed from the list.
 */
class SwipeActions private constructor(
    private val activity: SimpleActivity,
    private val list: RecyclerView,
    private val getTarget: (position: Int) -> ActionTarget?,
) : RecyclerView.ItemDecoration(), RecyclerView.OnItemTouchListener {

    private val density = activity.resources.displayMetrics.density
    private val slop = ViewConfiguration.get(activity).scaledTouchSlop
    private val triggerDistance = 84 * density
    private val backgroundPaint = Paint()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 15 * activity.resources.displayMetrics.scaledDensity
        typeface = activity.getPhoneFont(org.fossify.commons.R.attr.phoneFontCondensed, R.font.phone_condensed)
    }

    private var row: View? = null
    private var target: ActionTarget? = null
    private var startX = 0f
    private var startY = 0f
    private var isSwiping = false
    private var isArmed = false
    private var rightAction = QuickAction.NONE
    private var leftAction = QuickAction.NONE
    private var simColors = listOf<Int>()

    override fun onInterceptTouchEvent(recyclerView: RecyclerView, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                settle()
                startX = event.x
                startY = event.y
                row = recyclerView.findChildViewUnder(event.x, event.y)
                target = null
            }

            MotionEvent.ACTION_POINTER_DOWN -> row = null
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - startX
                val dy = event.y - startY
                if (row != null && abs(dy) > slop && abs(dy) > abs(dx)) row = null
                if (row != null && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f && begin(dx)) {
                    recyclerView.parent.requestDisallowInterceptTouchEvent(true)
                    startX = event.x
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> row = null
        }
        return false
    }

    private fun begin(dx: Float): Boolean {
        val view = row ?: return false
        val position = list.getChildAdapterPosition(view)
        target = if (position == RecyclerView.NO_POSITION) null else getTarget(position)
        val hasTwoSims = activity.areMultipleSIMsAvailable()
        rightAction = activity.config.swipeRightAction.forSimCount(hasTwoSims)
        leftAction = activity.config.swipeLeftAction.forSimCount(hasTwoSims)
        if (hasTwoSims) simColors = activity.getAvailableSIMCardLabels().sortedBy { it.id }.map { it.color }
        isSwiping = target != null && actionFor(dx) != QuickAction.NONE
        isArmed = false
        if (!isSwiping) row = null
        return isSwiping
    }

    private fun actionFor(dx: Float) = if (dx > 0) rightAction else leftAction

    @SuppressLint("InlinedApi")
    override fun onTouchEvent(recyclerView: RecyclerView, event: MotionEvent) {
        val view = row ?: return
        if (!isSwiping) return
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - startX
                if (actionFor(dx) == QuickAction.NONE) {
                    move(view, 0f)
                    isArmed = false
                    return
                }
                // free up to the trigger, then the row gets heavier
                val distance = abs(dx)
                val eased = min(distance, triggerDistance) + (distance - triggerDistance).coerceAtLeast(0f) * 0.35f
                move(view, eased * sign(dx))
                val armed = distance >= triggerDistance
                if (armed != isArmed) {
                    isArmed = armed
                    if (armed) TouchHaptics.click(view.context)
                    list.invalidate()
                }
            }

            MotionEvent.ACTION_UP -> finish(run = isArmed, dx = event.x - startX)
            MotionEvent.ACTION_CANCEL -> finish(run = false, dx = 0f)
        }
    }

    private fun move(view: View, x: Float) {
        view.translationX = x
        list.invalidate()
    }

    private fun finish(run: Boolean, dx: Float) {
        val swipedTarget = target
        val action = actionFor(dx)
        settle()
        if (run && swipedTarget != null) activity.runQuickAction(action, swipedTarget)
    }

    private fun settle() {
        val view = row
        isSwiping = false
        row = null
        if (view != null && view.translationX != 0f) {
            view.animate().translationX(0f).setDuration(180).setInterpolator(DecelerateInterpolator())
                .setUpdateListener { list.invalidate() }
                .withEndAction { view.animate().setUpdateListener(null) }
                .start()
        }
    }

    override fun onRequestDisallowInterceptTouchEvent(disallowIntercept: Boolean) = Unit

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (index in 0 until parent.childCount) {
            val view = parent.getChildAt(index)
            if (view.translationX != 0f) drawBehind(canvas, view)
        }
    }

    private fun drawBehind(canvas: Canvas, view: View) {
        val x = view.translationX
        val action = actionFor(x)
        if (action == QuickAction.NONE) return
        val top = view.top.toFloat()
        val bottom = view.bottom.toFloat()
        val simIndex = when (action) {
            QuickAction.CALL_SIM_1 -> 0
            QuickAction.CALL_SIM_2 -> 1
            else -> -1
        }
        val color = simColors.getOrNull(simIndex) ?: activity.getColor(R.color.call_green).takeIf { action == QuickAction.CALL }
            ?: activity.getColor(R.color.color_primary)
        val strength = (abs(x) / triggerDistance).coerceIn(0f, 1f)

        canvas.save()
        if (x > 0) canvas.clipRect(0f, top, x, bottom) else canvas.clipRect(view.width + x, top, view.width.toFloat(), bottom)
        backgroundPaint.color = color
        backgroundPaint.alpha = if (isArmed || !isSwiping) 0x70 else (0x18 + 0x28 * strength).toInt()
        canvas.drawRect(0f, top, view.width.toFloat(), bottom, backgroundPaint)

        val iconSize = 26 * density
        val centerY = (top + bottom) / 2
        val label = when (simIndex) {
            -1 -> ""
            else -> "SIM ${simIndex + 1}"
        }
        textPaint.color = activity.getProperTextColor()
        textPaint.alpha = (255 * strength).toInt()
        val centerX = if (x > 0) triggerDistance / 2 else view.width - triggerDistance / 2
        val iconTop = if (label.isEmpty()) centerY - iconSize / 2 else centerY - iconSize / 2 - 9 * density
        activity.getDrawable(action.icon)?.mutate()?.apply {
            setTint(activity.getProperTextColor())
            alpha = (255 * strength).toInt()
            setBounds((centerX - iconSize / 2).toInt(), iconTop.toInt(), (centerX + iconSize / 2).toInt(), (iconTop + iconSize).toInt())
            draw(canvas)
        }
        if (label.isNotEmpty()) {
            canvas.drawText(label, centerX - textPaint.measureText(label) / 2, iconTop + iconSize + 16 * density, textPaint)
        }
        canvas.restore()
    }

    companion object {
        fun attach(activity: SimpleActivity, list: RecyclerView, getTarget: (position: Int) -> ActionTarget?) {
            if (list.getTag(org.fossify.commons.R.id.has_swipe_actions) == true) return
            // tells MyViewPager to leave horizontal moves here alone
            list.setTag(org.fossify.commons.R.id.has_swipe_actions, true)
            val swipes = SwipeActions(activity, list, getTarget)
            list.addItemDecoration(swipes)
            list.addOnItemTouchListener(swipes)
        }
    }
}
