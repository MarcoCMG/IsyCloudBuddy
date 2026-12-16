package fr.sos82.isycloudbuddy

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * Installe [CrashGuard] le plus tôt possible : un ContentProvider à
 * initOrder élevé s'exécute avant androidx.startup (EmojiCompat…) et
 * avant Application.onCreate, donc un crash dans ces initializers est
 * aussi enregistré. Ne sert aucune donnée.
 */
class CrashGuardProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        val ctx = context ?: return false
        CrashGuard.install(ctx)
        CrashGuard.step(ctx, "provider_crashguard")
        return true
    }

    override fun query(
        uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri, values: ContentValues?, selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
