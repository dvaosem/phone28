package org.fossify.phone.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.fossify.commons.activities.LicenseActivity
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.launchActivityIntent
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.APP_ICON_IDS
import org.fossify.commons.helpers.APP_LAUNCHER_NAME
import org.fossify.commons.helpers.APP_LICENSES
import org.fossify.commons.helpers.LICENSE_AUTOFITTEXTVIEW
import org.fossify.commons.helpers.LICENSE_GLIDE
import org.fossify.commons.helpers.LICENSE_INDICATOR_FAST_SCROLL
import org.fossify.phone.BuildConfig
import org.fossify.phone.R
import org.fossify.phone.extensions.shareApp
import org.fossify.phone.databinding.ActivityAboutPhoneBinding
import org.fossify.phone.databinding.SheetActionRowBinding

class AboutPhoneActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityAboutPhoneBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.aboutBar), padBottomSystem = listOf(binding.aboutScroll))
        val textColor = getProperTextColor()
        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            aboutBack.setColorFilter(textColor)
            aboutBack.setOnClickListener { finish() }
            aboutName.setTextColor(textColor)
            aboutVersion.text = getString(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
            aboutVersion.setTextColor(textColor.adjustAlpha(0.65f))
            aboutBrand.setTextColor(getProperPrimaryColor())
            aboutBrand.setOnClickListener { open(WEBSITE) }
        }

        if (intent.getBooleanExtra(EXTRA_LICENSES, false)) showLicenses() else showAbout()
    }

    private fun showAbout() {
        addRow(R.drawable.ic_line_web, "dvaosem.com") { open(WEBSITE) }
        addRow(R.drawable.ic_line_mail, EMAIL) { launchActivityIntent(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", EMAIL, null)).putExtra(Intent.EXTRA_SUBJECT, "Phone28 ${BuildConfig.VERSION_NAME}")) }
        addRow(R.drawable.ic_line_history, getString(R.string.about_news)) { open("$REPOSITORY/releases") }
        addRow(R.drawable.ic_line_share, getString(R.string.about_share)) { shareApp() }
        addRow(R.drawable.ic_line_note, getString(R.string.about_licenses)) {
            startActivity(Intent(this, AboutPhoneActivity::class.java).putExtra(EXTRA_LICENSES, true))
        }

        addSection(R.string.about_support)
        addNote(R.string.about_support_note)
        addRow(R.drawable.ic_line_card_pay, getString(R.string.about_revolut)) { open(REVOLUT) }
        addRow(R.drawable.ic_line_wallet, "PayPal") { open(PAYPAL) }
    }

    // The GPL asks for these notices as long as the app is offered to others. Do not remove them.
    private fun showLicenses() {
        addNote(R.string.about_origin)
        addRow(R.drawable.ic_line_code, getString(R.string.about_source)) { open(REPOSITORY) }
        addRow(R.drawable.ic_line_note, "GNU GPL 3.0") { open("$REPOSITORY/blob/main/LICENSE") }
        addRow(R.drawable.ic_line_copy, getString(R.string.about_libraries)) {
            startActivity(
                Intent(this, LicenseActivity::class.java)
                    .putExtra(APP_ICON_IDS, getAppIconIDs())
                    .putExtra(APP_LAUNCHER_NAME, getAppLauncherName())
                    .putExtra(APP_LICENSES, LICENSE_GLIDE or LICENSE_INDICATOR_FAST_SCROLL or LICENSE_AUTOFITTEXTVIEW)
            )
        }
    }

    private fun open(url: String) = launchActivityIntent(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun addSection(@StringRes title: Int) = addText(title, 15f, getProperPrimaryColor(), topPadding = 22)

    private fun addNote(@StringRes note: Int) = addText(note, 14f, getProperTextColor().adjustAlpha(0.65f), topPadding = 6)

    private fun addText(@StringRes text: Int, size: Float, color: Int, topPadding: Int) {
        val density = resources.displayMetrics.density
        val side = (24 * density).toInt()
        binding.aboutRows.addView(TextView(this).apply {
            setText(text)
            textSize = size
            setTextColor(color)
            setLineSpacing(0f, 1.15f)
            setPadding(side, (topPadding * density).toInt(), side, (4 * density).toInt())
        })
    }

    private fun addRow(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
        SheetActionRowBinding.inflate(layoutInflater, binding.aboutRows, true).apply {
            rowIcon.setImageResource(icon)
            rowIcon.setColorFilter(getProperTextColor().adjustAlpha(0.65f))
            rowLabel.text = label
            rowLabel.setTextColor(getProperTextColor())
            root.setOnClickListener { onClick() }
        }
    }

    companion object {
        private const val WEBSITE = "https://dvaosem.com"
        private const val EMAIL = "info@dvaosem.com"
        private const val REPOSITORY = "https://github.com/dvaosem/phone28"
        private const val EXTRA_LICENSES = "licenses"
        private const val REVOLUT = "https://revolut.me/michae0n9b"
        private const val PAYPAL = "https://www.paypal.com/paypalme/dvaosem"
    }
}
