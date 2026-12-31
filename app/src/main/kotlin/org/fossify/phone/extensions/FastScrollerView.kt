package org.fossify.phone.extensions

import androidx.recyclerview.widget.RecyclerView
import com.reddit.indicatorfastscroll.FastScrollItemIndicator
import com.reddit.indicatorfastscroll.FastScrollerView
import org.fossify.commons.models.contacts.Contact
import org.fossify.phone.helpers.LetterIndex

fun FastScrollerView.setupWithContacts(recyclerView: RecyclerView, contacts: List<Contact>) {
    val letters = LetterIndex.tidy(contacts.map { it.getFirstLetter() })
    setupWithRecyclerView(recyclerView, { position -> FastScrollItemIndicator.Text(letters.getOrElse(position) { "" }) })
}
