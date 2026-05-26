package io.github.sebgh0.stickerexporter

import android.content.ContentProvider
import android.content.ContentValues
import android.content.UriMatcher
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.TextUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

class StickerContentProvider : ContentProvider() {

    companion object {
        // Constantes idénticas a las requeridas internamente por WhatsApp
        const val STICKER_PACK_IDENTIFIER_IN_QUERY = "sticker_pack_identifier"
        const val STICKER_PACK_NAME_IN_QUERY = "sticker_pack_name"
        const val STICKER_PACK_PUBLISHER_IN_QUERY = "sticker_pack_publisher"
        const val STICKER_PACK_ICON_IN_QUERY = "sticker_pack_icon"
        const val ANDROID_APP_DOWNLOAD_LINK_IN_QUERY = "android_play_store_link"
        const val IOS_APP_DOWNLOAD_LINK_IN_QUERY = "ios_app_download_link"
        const val PUBLISHER_EMAIL = "sticker_pack_publisher_email"
        const val PUBLISHER_WEBSITE = "sticker_pack_publisher_website"
        const val PRIVACY_POLICY_WEBSITE = "sticker_pack_privacy_policy_website"
        const val LICENSE_AGREEMENT_WEBSITE = "sticker_pack_license_agreement_website"
        const val IMAGE_DATA_VERSION = "image_data_version"
        const val AVOID_CACHE = "whatsapp_will_not_cache_stickers"
        const val ANIMATED_STICKER_PACK = "animated_sticker_pack"

        const val STICKER_FILE_NAME_IN_QUERY = "sticker_file_name"
        const val STICKER_FILE_EMOJI_IN_QUERY = "sticker_emoji"
        const val STICKER_FILE_ACCESSIBILITY_TEXT_IN_QUERY = "sticker_accessibility_text"

        private const val METADATA = "metadata"
        private const val METADATA_CODE = 1
        private const val METADATA_CODE_FOR_SINGLE_PACK = 2

        private const val STICKERS = "stickers"
        private const val STICKERS_CODE = 3

        private const val STICKERS_ASSET = "stickers_asset"
        private const val STICKERS_ASSET_CODE = 4
        private const val STICKER_PACK_TRAY_ICON_CODE = 5
    }

    private lateinit var matcher: UriMatcher

    override fun onCreate(): Boolean {
        // Forzamos la misma string exacta de tu Manifest para evitar discrepancias
        val authority = "io.github.sebgh0.stickerexporter.stickercontentprovider"

        matcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, METADATA, METADATA_CODE)
            addURI(authority, "$METADATA/*", METADATA_CODE_FOR_SINGLE_PACK)
            addURI(authority, "$STICKERS/*", STICKERS_CODE)
            addURI(authority, "$STICKERS_ASSET/*/tray.webp", STICKER_PACK_TRAY_ICON_CODE)
            addURI(authority, "$STICKERS_ASSET/*/*", STICKERS_ASSET_CODE)
        }
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        sortOrder: String?
    ): Cursor? {
        android.util.Log.d("PROVIDER", "query uri=$uri match=${matcher.match(uri)}")
        return when (matcher.match(uri)) {
            METADATA_CODE -> getPackForAllStickerPacks(uri)
            METADATA_CODE_FOR_SINGLE_PACK -> getCursorForSinglePack(uri)
            STICKERS_CODE -> getStickersForPack(uri)
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    private fun getPackForAllStickerPacks(uri: Uri): Cursor {
        val packsList = ArrayList<JSONObject>()
        val stickersDir = File(context!!.filesDir, "stickers")

        stickersDir.listFiles()?.forEach { packDir ->
            val contentsFile = File(packDir, "contents.json")
            if (contentsFile.exists()) {
                try {
                    val root = JSONObject(contentsFile.readText())
                    val packs = root.getJSONArray("sticker_packs")
                    for (i in 0 until packs.length()) {
                        packsList.add(packs.getJSONObject(i))
                    }
                } catch (e: Exception) {
                    android.util.Log.e("PROVIDER", "Error parsing metadata json", e)
                }
            }
        }
        return buildStickerPackCursor(uri, packsList)
    }

    private fun getCursorForSinglePack(uri: Uri): Cursor {
        val identifier = uri.lastPathSegment ?: return buildStickerPackCursor(uri, emptyList())
        val packsList = ArrayList<JSONObject>()
        val contentsFile = File(context!!.filesDir, "stickers/$identifier/contents.json")

        if (contentsFile.exists()) {
            try {
                val root = JSONObject(contentsFile.readText())
                val packs = root.getJSONArray("sticker_packs")
                if (packs.length() > 0) {
                    packsList.add(packs.getJSONObject(0))
                }
            } catch (e: Exception) {
                android.util.Log.e("PROVIDER", "Error parsing single pack json", e)
            }
        }
        return buildStickerPackCursor(uri, packsList)
    }

    private fun getStickersForPack(uri: Uri): Cursor {
        val identifier = uri.lastPathSegment ?: return MatrixCursor(arrayOf())
        val cursor = MatrixCursor(
            arrayOf(
                STICKER_FILE_NAME_IN_QUERY,
                STICKER_FILE_EMOJI_IN_QUERY,
                STICKER_FILE_ACCESSIBILITY_TEXT_IN_QUERY
            )
        )

        val contentsFile = File(context!!.filesDir, "stickers/$identifier/contents.json")
        if (contentsFile.exists()) {
            try {
                val root = JSONObject(contentsFile.readText())
                val pack = root.getJSONArray("sticker_packs").getJSONObject(0)
                val stickers = pack.getJSONArray("stickers")

                for (i in 0 until stickers.length()) {
                    val sticker = stickers.getJSONObject(i)
                    val emojisArray = sticker.optJSONArray("emojis") ?: JSONArray()

                    val emojisList = ArrayList<String>()
                    for (j in 0 until emojisArray.length()) {
                        val emoji = emojisArray.getString(j)
                        if (!TextUtils.isEmpty(emoji)) {
                            emojisList.add(emoji)
                        }
                    }

                    cursor.addRow(
                        arrayOf(
                            sticker.getString("image_file"),
                            TextUtils.join(",", emojisList),
                            sticker.optString("accessibility_text", "")
                        )
                    )
                }
            } catch (e: Exception) {
                android.util.Log.e("PROVIDER", "Error parsing stickers query", e)
            }
        }
        cursor.setNotificationUri(context!!.contentResolver, uri)
        return cursor
    }

    //  Construcción del MatrixCursor con los nombres fijos y el orden que Meta exige
    private fun buildStickerPackCursor(uri: Uri, jsonPacks: List<JSONObject>): Cursor {
        val cursor = MatrixCursor(
            arrayOf(
                STICKER_PACK_IDENTIFIER_IN_QUERY,
                STICKER_PACK_NAME_IN_QUERY,
                STICKER_PACK_PUBLISHER_IN_QUERY,
                STICKER_PACK_ICON_IN_QUERY,
                ANDROID_APP_DOWNLOAD_LINK_IN_QUERY,
                IOS_APP_DOWNLOAD_LINK_IN_QUERY,
                PUBLISHER_EMAIL,
                PUBLISHER_WEBSITE,
                PRIVACY_POLICY_WEBSITE,
                LICENSE_AGREEMENT_WEBSITE,
                IMAGE_DATA_VERSION,
                AVOID_CACHE,
                ANIMATED_STICKER_PACK
            )
        )

        for (pack in jsonPacks) {
            val builder = cursor.newRow()
            builder.add(pack.getString("identifier"))
            builder.add(pack.getString("name"))
            builder.add(pack.getString("publisher"))
            builder.add(pack.getString("tray_image_file"))
            builder.add(pack.optString("android_play_store_link", ""))
            builder.add(pack.optString("ios_app_store_link", ""))
            builder.add(pack.optString("publisher_email", ""))
            builder.add(pack.optString("publisher_website", ""))
            builder.add(pack.optString("privacy_policy_website", ""))
            builder.add(pack.optString("license_agreement_website", ""))
            builder.add(pack.optString("image_data_version", "1"))
            builder.add(if (pack.optBoolean("avoid_cache", false)) 1 else 0)
            builder.add(if (pack.optBoolean("animated_sticker_pack", false)) 1 else 0)
        }
        cursor.setNotificationUri(context!!.contentResolver, uri)
        return cursor
    }

    private fun getFileForUri(uri: Uri): File {
        val segments = uri.pathSegments
        if (segments.size < 2) {
            throw FileNotFoundException("URI insuficiente para extraer paths físicos: $uri")
        }
        val packId = segments[segments.size - 2]
        val fileName = segments[segments.size - 1]
        return File(context!!.filesDir, "stickers/$packId/$fileName")
    }

    override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor? {
        val match = matcher.match(uri)
        android.util.Log.d("PROVIDER_ASSET", "openAssetFile uri=$uri match=$match")

        if (match == STICKERS_ASSET_CODE || match == STICKER_PACK_TRAY_ICON_CODE) {
            try {
                val file = getFileForUri(uri)
                if (file.exists() && file.length() > 0L) {
                    val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                    return AssetFileDescriptor(pfd, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
                } else {
                    throw FileNotFoundException("Asset físico no encontrado en disco: ${file.absolutePath}")
                }
            } catch (e: Exception) {
                android.util.Log.e("PROVIDER_ASSET", "Error abriendo asset para WhatsApp", e)
                throw FileNotFoundException("Error mapeando descriptor: ${e.message}")
            }
        }
        return null
    }

    override fun getType(uri: Uri): String {
        return when (matcher.match(uri)) {
            METADATA_CODE -> "vnd.android.cursor.dir/vnd.${context!!.packageName}.metadata"
            METADATA_CODE_FOR_SINGLE_PACK -> "vnd.android.cursor.item/vnd.${context!!.packageName}.metadata"
            STICKERS_CODE -> "vnd.android.cursor.dir/vnd.${context!!.packageName}.stickers"
            STICKERS_ASSET_CODE -> "image/webp"
            // CORRECCIÓN EXIGIDA POR META: El tray icon debe responder como png al framework de Android
            STICKER_PACK_TRAY_ICON_CODE -> "image/png"
            else -> throw IllegalArgumentException("Unknown URI: $uri")
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?): Int = 0
}