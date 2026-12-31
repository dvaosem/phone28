package org.fossify.phone.fragments

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.phone.R
import org.fossify.phone.activities.MainActivity
import org.fossify.phone.databinding.ViewUpdateBarBinding
import org.fossify.phone.extensions.config
import org.fossify.phone.helpers.AppUpdate
import org.fossify.phone.helpers.CallManager
import org.fossify.phone.helpers.NoCall
import org.fossify.phone.helpers.Updater

/** The strip under the tabs that offers a new version. */
class UpdateBar(private val activity: MainActivity, private val binding: ViewUpdateBarBinding) {
    private var isBusy = false

    /** At most twice a day and without a word when there is no connection. */
    fun checkQuietly() {
        val config = activity.config
        val now = System.currentTimeMillis()
        if (!config.checkUpdates || isBusy || now - config.lastUpdateCheck in 0 until CHECK_INTERVAL_MS) return
        config.lastUpdateCheck = now
        activity.lifecycleScope.launch {
            val update = withContext(Dispatchers.IO) { runCatching { Updater.findUpdate() }.getOrNull() } ?: return@launch
            if (update.build != config.skippedUpdate) show(update)
        }
    }

    fun checkNow() {
        if (isBusy) return
        activity.toast(R.string.update_checking)
        activity.lifecycleScope.launch {
            withContext(Dispatchers.IO) { runCatching { Updater.findUpdate() } }
                .onSuccess { if (it == null) activity.toast(R.string.update_none) else show(it) }
                .onFailure { activity.toast(R.string.update_no_connection) }
        }
    }

    fun show(update: AppUpdate) {
        val textColor = activity.getProperTextColor()
        binding.apply {
            root.isVisible = true
            updateText.text = activity.getString(R.string.update_available, update.build)
            updateText.setTextColor(textColor)
            updateButton.setTextColor(activity.getProperPrimaryColor())
            updateButton.isVisible = true
            updateClose.isVisible = true
            updateClose.setColorFilter(textColor.adjustAlpha(0.6f))
            updateClose.setOnClickListener {
                activity.config.skippedUpdate = update.build
                root.isVisible = false
            }
            updateButton.setOnClickListener { start(update) }
        }
    }

    private fun start(update: AppUpdate) {
        if (isBusy) return
        // Android closes the app while it installs, that must not cut a call
        if (CallManager.getPhoneState() !is NoCall) {
            activity.toast(R.string.update_after_call)
            return
        }
        if (!activity.packageManager.canRequestPackageInstalls()) {
            activity.toast(R.string.update_allow)
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
            return
        }

        isBusy = true
        binding.updateButton.isVisible = false
        binding.updateClose.isVisible = false
        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val file = Updater.download(activity, update) { percent ->
                        activity.runOnUiThread { binding.updateText.text = activity.getString(R.string.update_downloading, percent) }
                    }
                    if (CallManager.getPhoneState() !is NoCall) false else true.also { Updater.install(activity, file) }
                }
            }
            isBusy = false
            show(update)
            result.onSuccess { isStarted -> if (!isStarted) activity.toast(R.string.update_after_call) }
                .onFailure { activity.showErrorToast(it.message ?: it.toString()) }
        }
    }

    companion object {
        private const val CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L
    }
}
