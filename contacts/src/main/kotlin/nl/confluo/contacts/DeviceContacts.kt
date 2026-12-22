package nl.confluo.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat

/** Reads the Android address book, which already contains the contacts synced by Google, Exchange and other accounts. */
object DeviceContacts {
    /** Reads the single entry the user chose in the system picker, which needs no permission. */
    fun readPicked(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(ContactsContract.Data.DISPLAY_NAME_PRIMARY, ContactsContract.Data.DATA1), null, null, null)?.use { c ->
            if (!c.moveToFirst() || c.getString(1).isNullOrBlank()) null
            else (c.getString(0) ?: c.getString(1)).replace('\t', ' ') + "\t" + c.getString(1)
        }

    fun load(context: Context): List<Person> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        class Builder(var name: String = "", var photo: String? = null) {
            val phones = mutableListOf<String>()
            val emails = mutableListOf<String>()
            val accounts = mutableSetOf<String>()
        }
        val people = LinkedHashMap<String, Builder>()
        val columns = arrayOf(
            ContactsContract.Data.CONTACT_ID, ContactsContract.Data.DISPLAY_NAME_PRIMARY, ContactsContract.Data.MIMETYPE,
            ContactsContract.Data.DATA1, ContactsContract.Data.PHOTO_THUMBNAIL_URI, ContactsContract.RawContacts.ACCOUNT_NAME,
        )
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI, columns, "${ContactsContract.Data.MIMETYPE} IN (?, ?)",
            arrayOf(Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val b = people.getOrPut(c.getString(0)) { Builder() }
                b.name = c.getString(1).orEmpty()
                val value = c.getString(3) ?: continue
                if (c.getString(2) == Phone.CONTENT_ITEM_TYPE) b.phones += value else b.emails += value
                b.photo = b.photo ?: c.getString(4)
                c.getString(5)?.let { b.accounts += it }
            }
        }
        return Merger.merge(people.map { (id, b) -> RawContact(id, b.name, b.phones, b.emails, b.photo, b.accounts.toList()) })
    }
}
