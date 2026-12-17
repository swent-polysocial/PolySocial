// Contributors: OpenAI Codex (local reconciliation of queued profile edits, #644).
package com.polysocial.model.user

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.firestore.FieldValue
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import org.json.JSONArray
import org.json.JSONObject

/** Fingerprint of the submitted fields. The receipt contains no editable profile values. */
internal data class ProfileDetailsReceipt(
    val uid: String,
    val id: String,
    val fields: List<String>,
    val fingerprint: String,
) {
  fun matches(values: Map<String, Any>): Boolean = fingerprint == fingerprint(fields, values)

  companion object {
    fun create(uid: String, changes: Map<String, Any>): ProfileDetailsReceipt {
      val fields = changes.keys.sorted()
      return ProfileDetailsReceipt(
          uid,
          UUID.randomUUID().toString(),
          fields,
          fingerprint(fields, changes),
      )
    }

    private fun fingerprint(fields: List<String>, values: Map<String, Any>): String {
      val canonical = JSONArray()
      for (field in fields) {
        canonical.put(field)
        val value = values[field]
        canonical.put(
            when {
              value is List<*> -> JSONArray(value)
              value is FieldValue || value == null -> JSONObject.NULL
              else -> value
            }
        )
      }
      val hash = MessageDigest.getInstance("SHA-256").digest(canonical.toString().toByteArray())
      return Base64.getEncoder().encodeToString(hash)
    }
  }
}

/** Backup-excluded, device-only record for the last submitted details write. Call off Main. */
@Singleton
internal class ProfileDetailsReceiptStore(private val preferences: SharedPreferences) {
  @Inject
  constructor(
      @ApplicationContext context: Context
  ) : this(context.getSharedPreferences("profile_details_sync", Context.MODE_PRIVATE))

  @Synchronized
  fun read(uid: String): ProfileDetailsReceipt? =
      preferences.getString(KEY, null)?.let { text ->
        val value = JSONObject(text)
        if (value.getString("uid") != uid) return null
        val fields = value.getJSONArray("fields")
        ProfileDetailsReceipt(
            uid,
            value.getString("id"),
            List(fields.length()) { fields.getString(it) },
            value.getString("fingerprint"),
        )
      }

  @Synchronized
  fun save(receipt: ProfileDetailsReceipt) {
    val value =
        JSONObject()
            .put("uid", receipt.uid)
            .put("id", receipt.id)
            .put("fields", JSONArray(receipt.fields))
            .put("fingerprint", receipt.fingerprint)
    persist { putString(KEY, value.toString()) }
  }

  @Synchronized
  fun clearIfCurrent(receipt: ProfileDetailsReceipt) {
    if (read(receipt.uid) == receipt) clear()
  }

  @Synchronized fun clear() = persist { remove(KEY) }

  // The write must reach disk before submitting the Firestore batch.
  @SuppressLint("UseKtx")
  private fun persist(change: SharedPreferences.Editor.() -> Unit) {
    if (!preferences.edit().apply(change).commit())
        throw IOException("Could not save profile sync status")
  }

  private companion object {
    const val KEY = "receipt"
  }
}
