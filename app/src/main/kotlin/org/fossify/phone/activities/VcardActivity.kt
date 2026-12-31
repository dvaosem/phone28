package org.fossify.phone.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fossify.commons.extensions.getAlertDialogBuilder
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.helpers.PERMISSION_WRITE_CONTACTS
import org.fossify.phone.R
import org.fossify.phone.helpers.ContactStore
import org.fossify.phone.helpers.LoadedContacts
import org.fossify.phone.helpers.Vcard
import org.fossify.phone.helpers.VcardReader
import java.io.File

/** Opens contact cards (.vcf) from other apps. One goes to the editor, more of them are saved after a question. */
class VcardActivity : SimpleActivity() {
    private val store by lazy { ContactStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        lifecycleScope.launch {
            val cards = withContext(Dispatchers.IO) { runCatching { read(uri!!) }.getOrDefault(emptyList()) }
            when (cards.size) {
                0 -> {
                    toast(R.string.card_unreadable)
                    finish()
                }

                1 -> {
                    val photo = withContext(Dispatchers.IO) { cards[0].photo?.let(::keepPhoto) }
                    startActivity(EditContactActivity.getIntent(this@VcardActivity, cards[0].rows, photo))
                    finish()
                }

                else -> handlePermission(PERMISSION_WRITE_CONTACTS) { granted -> if (granted) ask(cards) else finish() }
            }
        }
    }

    private fun read(uri: Uri): List<Vcard> = contentResolver.openInputStream(uri)!!.use { VcardReader.read(it.readBytes()) }

    private fun keepPhoto(bytes: ByteArray): Uri = Uri.fromFile(File(cacheDir, "card_photo").apply { writeBytes(bytes) })

    private fun ask(cards: List<Vcard>) {
        lifecycleScope.launch {
            val account = withContext(Dispatchers.IO) { store.pickAccount(store.getAccounts()) }
            getAlertDialogBuilder()
                .setMessage(getString(R.string.cards_question, cards.size, store.labelOf(account)))
                .setNegativeButton(R.string.cancel) { _, _ -> finish() }
                .setPositiveButton(R.string.cards_save) { _, _ -> saveAll(cards) }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    private fun saveAll(cards: List<Vcard>) {
        toast(R.string.cards_saving)
        lifecycleScope.launch {
            var saved = 0
            withContext(Dispatchers.IO) {
                runCatching {
                    val account = store.pickAccount(store.getAccounts())
                    cards.forEach { card ->
                        val id = store.save(null, account, emptyList(), card.rows)
                        saved++
                        // a broken photo is no reason to stop
                        card.photo?.let { photo -> runCatching { store.savePhoto(id, keepPhoto(photo)) } }
                    }
                }
            }.onFailure { showErrorToast(it.toString()) }
            LoadedContacts.invalidate()
            toast(getString(R.string.cards_saved, saved, cards.size))
            finish()
        }
    }
}
