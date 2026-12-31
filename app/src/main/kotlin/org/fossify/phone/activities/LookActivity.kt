package org.fossify.phone.activities

import org.fossify.phone.databinding.ItemOptionBinding
import android.view.View
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.graphics.ColorUtils
import androidx.core.view.isInvisible
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.getPhoneFont
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.FONT_SIZE_EXTRA_LARGE
import org.fossify.commons.helpers.FONT_SIZE_LARGE
import org.fossify.commons.helpers.FONT_SIZE_MEDIUM
import org.fossify.commons.helpers.FONT_SIZE_SMALL
import org.fossify.phone.R
import org.fossify.phone.databinding.ActivityLookBinding
import org.fossify.phone.databinding.ItemColorBinding
import org.fossify.phone.databinding.ItemGroupChipBinding
import org.fossify.phone.databinding.SheetActionRowBinding
import org.fossify.phone.dialogs.FontSheet
import org.fossify.phone.extensions.config
import org.fossify.phone.models.Skin
import org.fossify.phone.views.SkinPreview

/** Skins, colours, font and sizes on one screen. */
class LookActivity : SimpleActivity() {
    private val binding by viewBinding(ActivityLookBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        setupEdgeToEdge(padTopSystem = listOf(binding.lookBar), padBottomSystem = listOf(binding.lookScroll))
        binding.apply {
            root.setBackgroundColor(getProperBackgroundColor())
            lookBack.setColorFilter(getProperTextColor())
            lookBack.setOnClickListener { finish() }
            lookTitle.setTextColor(getProperTextColor())
            arrayOf(lookSkinsLabel, lookColorsLabel, lookFontLabel, lookSizeLabel, lookKeypadLabel, lookCallLabel).forEach { it.setTextColor(getProperPrimaryColor()) }

            addSkin(lookSkins1, Skin.AUTO, listOf(Skin.forMode(isDark = false), Skin.forMode(isDark = true)))
            listOf(Skin.GRAFIT, Skin.UHLIE).forEach { addSkin(lookSkins1, it.id, listOf(it)) }
            listOf(Skin.HLINA, Skin.PIESOK, Skin.PAPIER).forEach { addSkin(lookSkins2, it.id, listOf(it)) }

            addColor(R.string.color_background, config.backgroundColor) { config.backgroundColor = it }
            addColor(R.string.color_text, config.textColor) { config.textColor = it }
            addColor(R.string.color_accent, config.primaryColor) {
                config.primaryColor = it
                config.accentColor = it
            }

            val font = config.appFont
            addRow(lookFonts, if (font.labelRes == 0) font.label else getString(font.labelRes), "0123") { FontSheet(this@LookActivity).show() }
            addRow(lookCall, getString(R.string.call_look), "") { startActivity(Intent(this@LookActivity, CallLookActivity::class.java)) }
            addRow(lookKeypad, getString(R.string.keypad_size), "") {
                startActivity(
                    Intent(this@LookActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_RESIZE_KEYPAD, true)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
            }
        }
        showGridChoice()
        showSizes()
    }

    private fun showGridChoice() {
        binding.lookKeypad.findViewWithTag<View>(TAG_GRID)?.let { binding.lookKeypad.removeView(it) }
        ItemOptionBinding.inflate(layoutInflater, binding.lookKeypad, false).apply {
            root.tag = TAG_GRID
            optionLabel.setText(R.string.key_grid)
            optionLabel.setTextColor(getProperTextColor())
            listOf(true to R.string.yes, false to R.string.no).forEach { (value, label) ->
                val isPicked = config.keyGrid == value
                ItemGroupChipBinding.inflate(layoutInflater, optionChoices, true).root.apply {
                    setText(label)
                    isSelected = isPicked
                    backgroundTintList = ColorStateList.valueOf(if (isPicked) getProperPrimaryColor() else getProperTextColor().adjustAlpha(0.1f))
                    setTextColor(if (isPicked) getProperBackgroundColor() else getProperTextColor())
                    setOnClickListener {
                        config.keyGrid = value
                        showGridChoice()
                    }
                }
            }
            binding.lookKeypad.addView(root)
        }
    }

    private fun addSkin(row: LinearLayout, id: Int, skins: List<Skin>) {
        val isPicked = config.skin == id
        val name = getString(Skin.labelOf(id))
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            contentDescription = name
            isSelected = isPicked
            addView(SkinPreview(context, skins, isPicked, getProperPrimaryColor()))
            addView(TextView(context).apply {
                text = name
                gravity = Gravity.CENTER
                textSize = 15f
                typeface = getPhoneFont(org.fossify.commons.R.attr.phoneFontCondensed, R.font.phone_condensed)
                setTextColor(if (isPicked) getProperPrimaryColor() else getProperTextColor())
            })
            setOnClickListener {
                Skin.apply(this@LookActivity, id)
                recreate()
            }
        }
        row.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun addColor(@StringRes label: Int, color: Int, save: (Int) -> Unit) {
        ItemColorBinding.inflate(layoutInflater, binding.lookColors, true).apply {
            colorLabel.setText(label)
            colorLabel.setTextColor(getProperTextColor())
            colorDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke(resources.displayMetrics.density.toInt(), getProperTextColor().adjustAlpha(0.4f))
            }
            root.setOnClickListener {
                ColorPickerDialog(this@LookActivity, color) { wasPositivePressed, picked ->
                    if (wasPositivePressed && picked != color) applyColor(picked, save)
                }
            }
        }
    }

    private fun applyColor(color: Int, save: (Int) -> Unit) {
        val before = Triple(config.backgroundColor, config.textColor, config.primaryColor)
        save(color)
        // the app would become unreadable and there would be no way back
        if (listOf(config.textColor, config.primaryColor).any { ColorUtils.calculateContrast(it or OPAQUE, config.backgroundColor or OPAQUE) < MIN_CONTRAST }) {
            config.backgroundColor = before.first
            config.textColor = before.second
            config.primaryColor = before.third
            config.accentColor = before.third
            toast(R.string.color_unreadable)
            return
        }
        config.skin = Skin.CUSTOM
        config.isSystemThemeEnabled = false
        recreate()
    }

    private fun showSizes() {
        binding.lookSizes.removeAllViews()
        listOf(
            FONT_SIZE_SMALL to R.string.small, FONT_SIZE_MEDIUM to R.string.medium,
            FONT_SIZE_LARGE to R.string.large, FONT_SIZE_EXTRA_LARGE to R.string.extra_large
        ).forEach { (size, label) ->
            val isPicked = config.fontSize == size
            ItemGroupChipBinding.inflate(layoutInflater, binding.lookSizes, true).root.apply {
                setText(label)
                isSelected = isPicked
                backgroundTintList = ColorStateList.valueOf(if (isPicked) getProperPrimaryColor() else getProperTextColor().adjustAlpha(0.1f))
                setTextColor(if (isPicked) getProperBackgroundColor() else getProperTextColor())
                setOnClickListener {
                    config.fontSize = size
                    showSizes()
                }
            }
        }
    }

    private fun addRow(parent: LinearLayout, label: String, value: String, onClick: () -> Unit) {
        SheetActionRowBinding.inflate(layoutInflater, parent, true).apply {
            rowIcon.layoutParams = rowIcon.layoutParams.apply { width = 0 }
            rowIcon.isInvisible = true
            (rowLabel.layoutParams as LinearLayout.LayoutParams).marginStart = 0
            rowLabel.text = label
            rowLabel.setTextColor(getProperTextColor())
            rowValue.text = value
            rowValue.textSize = 18f
            rowValue.setTextColor(getProperTextColor().adjustAlpha(0.65f))
            root.setOnClickListener { onClick() }
        }
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
        const val MIN_CONTRAST = 2.0
        const val TAG_GRID = "grid"
    }
}
