package io.github.sebgh0.stickerexporter

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL

object StickerExporter {

    suspend fun prepareExport(
        context: Context,
        packName: String,
        stickers: List<StickerAdapter.StickerItem>
    ): Result<Intent> = withContext(Dispatchers.IO) {
        android.util.Log.d("EXPORTER_TRACE", "=== INICIANDO PREPARE EXPORT ===")
        android.util.Log.d("EXPORTER_TRACE", "PackName: $packName, Cantidad de stickers recibidos: ${stickers.size}")

        if (stickers.isEmpty()) {
            android.util.Log.e("EXPORTER_TRACE", "ERROR: La lista de stickers llegó VACÍA al Exporter.")
            return@withContext Result.failure(Exception("La lista de stickers está vacía"))
        }

        try {
            val packDir = File(context.filesDir, "stickers/$packName")
            android.util.Log.d("EXPORTER_TRACE", "Ruta del pack: ${packDir.absolutePath}")

            if (packDir.exists()) {
                val deleted = packDir.deleteRecursively()
                android.util.Log.d("EXPORTER_TRACE", "Directorio anterior borrado: $deleted")
            }
            val created = packDir.mkdirs()
            android.util.Log.d("EXPORTER_TRACE", "Directorio nuevo creado: $created")

            val decodeOptions = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            // 1. Procesamiento de Stickers individuales
            stickers.forEachIndexed { index, sticker ->
                android.util.Log.d("EXPORTER_TRACE", "Procesando sticker e index [$index] -> URL: ${sticker.filePath}")

                // Forzar lectura de bytes
                val bytes = try {
                    URL(sticker.filePath).readBytes()
                } catch (e: Exception) {
                    android.util.Log.e("EXPORTER_TRACE", "FALLÓ la descarga de bytes para sticker $index", e)
                    throw e
                }
                android.util.Log.d("EXPORTER_TRACE", "Descargados ${bytes.size} bytes para sticker $index")

                val originalBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
                if (originalBitmap == null) {
                    android.util.Log.e("EXPORTER_TRACE", "CRÍTICO: BitmapFactory.decodeByteArray devolvió NULL en sticker $index. ¿El formato de URL es válido?")
                    throw Exception("No se pudo decodificar el bitmap del sticker $index")
                }
                android.util.Log.d("EXPORTER_TRACE", "Bitmap decodificado original: W=${originalBitmap.width}, H=${originalBitmap.height}")

                // Crear lienzo 512x512
                val finalStickerBitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(finalStickerBitmap)

                val scale = minOf(512f / originalBitmap.width, 512f / originalBitmap.height)
                val xOffset = (512f - originalBitmap.width * scale) / 2f
                val yOffset = (512f - originalBitmap.height * scale) / 2f

                val matrix = Matrix().apply {
                    postScale(scale, scale)
                    postTranslate(xOffset, yOffset)
                }

                canvas.drawBitmap(originalBitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG))

                val file = File(packDir, "$index.webp")
                var quality = 85
                var compressed: ByteArray

                do {
                    val baos = ByteArrayOutputStream()
                    @Suppress("DEPRECATION")
                    finalStickerBitmap.compress(Bitmap.CompressFormat.WEBP, quality, baos)
                    compressed = baos.toByteArray()
                    quality = maxOf(10, quality - 10)
                } while (compressed.size > 100 * 1024 && quality > 10)

                file.writeBytes(compressed)

                android.util.Log.d("EXPORTER_TRACE", "Guardado sticker $index en: ${file.name} | Peso final: ${compressed.size / 1024}KB | Calidad: $quality")

                finalStickerBitmap.recycle()
                originalBitmap.recycle()
            }

            // 2. Procesamiento del Tray Icon (96x96)
            android.util.Log.d("EXPORTER_TRACE", "Iniciando creación de Tray Icon usando el primer sticker...")
            val trayBytes = URL(stickers[0].filePath).readBytes()
            val trayOriginal = BitmapFactory.decodeByteArray(trayBytes, 0, trayBytes.size, decodeOptions)
                ?: throw Exception("No se pudo decodificar el tray original")

            val finalTrayBitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            val trayCanvas = Canvas(finalTrayBitmap)

            val trayScale = minOf(96f / trayOriginal.width, 96f / trayOriginal.height)
            val trayXOffset = (96f - trayOriginal.width * trayScale) / 2f
            val trayYOffset = (96f - trayOriginal.height * trayScale) / 2f

            val trayMatrix = Matrix().apply {
                postScale(trayScale, trayScale)
                postTranslate(trayXOffset, trayYOffset)
            }

            trayCanvas.drawBitmap(trayOriginal, trayMatrix, Paint(Paint.FILTER_BITMAP_FLAG))

            val trayFile = File(packDir, "tray.webp")
            var trayQuality = 85
            var trayCompressed: ByteArray

            do {
                val baos = ByteArrayOutputStream()
                @Suppress("DEPRECATION")
                finalTrayBitmap.compress(Bitmap.CompressFormat.WEBP, trayQuality, baos)
                trayCompressed = baos.toByteArray()
                trayQuality = maxOf(10, trayQuality - 10)
            } while (trayCompressed.size > 40 * 1024 && trayQuality > 10)

            trayFile.writeBytes(trayCompressed)
            android.util.Log.d("EXPORTER_TRACE", "Tray Icon guardado exitosamente. Peso: ${trayCompressed.size / 1024}KB")

            finalTrayBitmap.recycle()
            trayOriginal.recycle()

            // 3. Crear el JSON de manifiesto
            android.util.Log.d("EXPORTER_TRACE", "Construyendo contents.json...")
            val jsonStickers = JSONArray()
            stickers.forEachIndexed { index, _ ->
                val stickerJson = JSONObject().apply {
                    put("image_file", "$index.webp")
                    put("emojis", JSONArray().put("😀"))
                }
                jsonStickers.put(stickerJson)
            }

            val stickerPack = JSONObject().apply {
                put("identifier", packName)
                put("name", packName)
                put("publisher", "StickerExporter")
                put("tray_image_file", "tray.webp")
                put("image_data_version", "1")
                put("avoid_cache", false)
                put("animated_sticker_pack", false)
                put("publisher_email", "")
                put("publisher_website", "")
                put("privacy_policy_website", "")
                put("license_agreement_website", "")
                put("stickers", jsonStickers)
            }

            val root = JSONObject().apply {
                put("android_play_store_link", "")
                put("ios_app_store_link", "")
                put("sticker_packs", JSONArray().put(stickerPack))
            }

            val contentsFile = File(packDir, "contents.json")
            contentsFile.writeText(root.toString(2))
            android.util.Log.d("EXPORTER_TRACE", "contents.json creado exitosamente.")

            // 4. Configuración del Intent
            val authority = "${context.packageName}.stickercontentprovider"
            android.util.Log.d("EXPORTER_TRACE", "Preparando Intent con Authority: $authority")

            val intent = Intent("com.whatsapp.intent.action.ENABLE_STICKER_PACK").apply {
                putExtra("sticker_pack_id", packName)
                putExtra("sticker_pack_name", packName)
                putExtra("sticker_pack_authority", authority)
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val packageManager = context.packageManager
            val whatsappPackage = when {
                isPackageInstalled("com.whatsapp", packageManager) -> "com.whatsapp"
                isPackageInstalled("com.whatsapp.w4b", packageManager) -> "com.whatsapp.w4b"
                else -> null
            }

            if (whatsappPackage != null) {
                android.util.Log.d("EXPORTER_TRACE", "WhatsApp detectado: $whatsappPackage. Intent configurado con éxito.")
                intent.setPackage(whatsappPackage)
                Result.success(intent)
            } else {
                android.util.Log.e("EXPORTER_TRACE", "ERROR: WhatsApp no está instalado en el dispositivo.")
                throw Exception("WhatsApp no está instalado")
            }

        } catch (e: Exception) {
            android.util.Log.e("EXPORTER_TRACE", "OCURRIÓ UNA EXCEPCIÓN DENTRO DEL TRY BLOCK", e)
            Result.failure(e)
        }
    }

    private fun isPackageInstalled(packageName: String, packageManager: android.content.pm.PackageManager): Boolean {
        return try {
            packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
            false
        }
    }
}