package org.fossify.phone.adapters

import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import org.fossify.commons.extensions.adjustAlpha
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getTextSize
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.phone.R
import org.fossify.phone.activities.SimpleActivity
import org.fossify.phone.databinding.ItemRecentCallBinding
import org.fossify.phone.models.DialResult

/** Contacts and numbers found while typing on the dialpad. */
class DialResultsAdapter(
    private val activity: SimpleActivity,
    private val onClick: (DialResult) -> Unit,
    private val onPhoto: (DialResult) -> Unit,
    private val onLongClick: (DialResult) -> Unit,
    private val onCard: (DialResult) -> Unit,
) : RecyclerView.Adapter<DialResultsAdapter.Holder>() {
    private var items = listOf<DialResult>()

    class Holder(val binding: ItemRecentCallBinding) : RecyclerView.ViewHolder(binding.root)

    @Suppress("NotifyDataSetChanged")
    fun submit(newItems: List<DialResult>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun getItem(position: Int) = items.getOrNull(position)

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemRecentCallBinding.inflate(activity.layoutInflater, parent, false))

    override fun onViewRecycled(holder: Holder) {
        if (!activity.isDestroyed && !activity.isFinishing) {
            Glide.with(activity).clear(holder.binding.itemRecentsImage)
        }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        val textColor = activity.getProperTextColor()
        val secondaryColor = textColor.adjustAlpha(0.7f)
        val fontSize = activity.getTextSize()
        holder.binding.apply {
            root.setBackgroundResource(TypedValue().also {
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true)
            }.resourceId)

            itemRecentsName.text = highlight(item.name, item.nameRange)
            itemRecentsName.setTextColor(textColor)
            itemRecentsName.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 1.12f)

            itemRecentsCompany.text = item.company
            itemRecentsCompanyRow.beVisibleIf(item.company.isNotEmpty())
            itemRecentsCompany.setTextColor(secondaryColor)
            itemRecentsCompany.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.9f)

            val number = highlight(if (item.type.isEmpty()) item.number else "${item.number}  ${item.type}", item.numberRange)
            itemRecentsNumber.text = if (item.contact == null) "" else number
            if (item.contact == null) itemRecentsName.text = highlight(item.number, item.numberRange)
            itemRecentsNumber.setTextColor(secondaryColor)
            itemRecentsNumber.setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize * 0.9f)

            itemRecentsType.beGone()
            itemRecentsSim.beGone()
            itemRecentsDateTime.beGone()
            itemRecentsDay.beGone()
            itemRecentsCompanyDay.beGone()
            itemRecentsCount.beGone()

            SimpleContactsHelper(activity).loadContactImage(item.contact?.photoUri.orEmpty(), itemRecentsImage, item.name)
            itemRecentsImage.setOnClickListener { onPhoto(item) }
            itemRecentsCard.setImageResource(if (item.contact == null) R.drawable.ic_line_person_add else R.drawable.ic_line_card)
            itemRecentsCard.setColorFilter(secondaryColor)
            itemRecentsCard.setOnClickListener { onCard(item) }
            root.setOnClickListener { onClick(item) }
            root.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }
    }

    private fun highlight(text: String, range: IntRange?): CharSequence {
        if (range == null || range.last >= text.length) return text
        return SpannableString(text).apply {
            setSpan(ForegroundColorSpan(activity.getProperPrimaryColor()), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.BOLD), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }
}
