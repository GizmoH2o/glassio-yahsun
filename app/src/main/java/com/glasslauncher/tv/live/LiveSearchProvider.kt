package com.glasslauncher.tv.live

import android.app.SearchManager
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.BaseColumns

/**
 * Live TV's channels in the TV's own search ("TLC", "TLC USA"): a few that fit, each opening Live TV on it
 * (LiveVoiceActivity). Only the system's search may read it (GLOBAL_SEARCH, in the manifest); whether Google TV shows
 * apps' results there is the TV's choice. Off with the voice setting (LiveVoice.apply).
 */
class LiveSearchProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        val out = MatrixCursor(COLUMNS)
        val c = context
        if (c == null || !LiveOptions.voiceChannels(c) || !Xtream.ready(c)) return out
        val said = if (args != null && args.size > 0) args[0] else uri.lastPathSegment
        if (said == null || said.jtrim().isEmpty() || SearchManager.SUGGEST_URI_PATH_QUERY == said) return out
        val cat = LiveVoice.catalog(c) ?: return out
        val found = cat.some(LiveVoice.parse(said), 5)
        var row = 0
        for (ch in found) {
            val cc = cat.countryOf(ch)
            val name = LiveCountry.split(ch.name).name
            val line = "Live TV" + (if (ch.num > 0) "  ·  " + ch.num else "") + (if (cc.isEmpty()) "" else "  ·  $cc")
            out.addRow(arrayOf<Any?>(row++, if (name.isEmpty()) ch.name else name, line, if (ch.logo == null) "" else ch.logo,
                ch.id.toString(), 1, "video/mp2t"))
        }
        return out
    }

    override fun getType(uri: Uri): String = SearchManager.SUGGEST_MIME_TYPE

    override fun insert(uri: Uri, values: ContentValues?): Uri? {
        throw UnsupportedOperationException()
    }

    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
        throw UnsupportedOperationException()
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
        throw UnsupportedOperationException()
    }

    companion object {
        private val COLUMNS = arrayOf(BaseColumns._ID, SearchManager.SUGGEST_COLUMN_TEXT_1, SearchManager.SUGGEST_COLUMN_TEXT_2,
            SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE, SearchManager.SUGGEST_COLUMN_INTENT_DATA_ID,
            SearchManager.SUGGEST_COLUMN_IS_LIVE, SearchManager.SUGGEST_COLUMN_CONTENT_TYPE)
    }
}
