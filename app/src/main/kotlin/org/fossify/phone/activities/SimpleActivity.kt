package org.fossify.phone.activities

import android.content.res.Resources
import android.os.Bundle
import android.view.MotionEvent
import org.fossify.commons.activities.BaseSimpleActivity
import org.fossify.phone.R
import org.fossify.phone.extensions.config
import org.fossify.phone.helpers.TouchHaptics
import org.fossify.phone.models.Skin

open class SimpleActivity : BaseSimpleActivity() {
    private var shownLook = emptyList<Int>()
    private val haptics by lazy { TouchHaptics(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // the day and night skin follows the phone, others are already stored in the colours
        if (config.skin == Skin.AUTO) Skin.apply(this, Skin.AUTO)
        shownLook = getLook()
        super.onCreate(savedInstanceState)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        haptics.onTouch(window.decorView, event)
        return super.dispatchTouchEvent(event)
    }

    override fun onResume() {
        super.onResume()
        if (shownLook != getLook()) recreate()
    }

    override fun onApplyThemeResource(theme: Resources.Theme, resid: Int, first: Boolean) {
        super.onApplyThemeResource(theme, resid, first)
        theme.applyStyle(config.appFont.style, true)
    }

    private fun getLook() = config.run { listOf(backgroundColor, textColor, primaryColor, appFont.id) }

    override fun getAppIconIDs() = arrayListOf(R.mipmap.ic_launcher)

    override fun getAppLauncherName() = getString(R.string.app_launcher_name)

    override fun getRepositoryName() = "Phone"
}
