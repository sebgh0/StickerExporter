    package io.github.sebgh0.stickerexporter

    import android.content.Intent
    import android.net.Uri
    import android.os.Bundle
    import android.view.View
    import android.widget.Button
    import android.widget.EditText
    import android.widget.ProgressBar
    import android.widget.TextView
    import android.widget.Toast
    import androidx.appcompat.app.AppCompatActivity
    import androidx.recyclerview.widget.GridLayoutManager
    import androidx.recyclerview.widget.RecyclerView
    import io.github.sebgh0.stickerexporter.data.local.prefs.TokenManager
    import kotlinx.coroutines.CoroutineScope
    import kotlinx.coroutines.Dispatchers
    import kotlinx.coroutines.launch
    import okhttp3.*
    import org.json.JSONObject
    import java.io.IOException
    import java.util.concurrent.atomic.AtomicInteger

    class MainActivity : AppCompatActivity() {

        val tokenManager by lazy { TokenManager(this) }
        private val client = OkHttpClient()
        private val stickerList = mutableListOf<StickerAdapter.StickerItem>()
        private lateinit var adapter: StickerAdapter
        private lateinit var progressBar: ProgressBar

        private val EXPORT_REQUEST_CODE = 200

        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(R.layout.activity_main)

            val etPackName = findViewById<EditText>(R.id.etPackName)
            val btnSearch = findViewById<Button>(R.id.btnSearch)
            val btnSelectAll = findViewById<Button>(R.id.btnSelectAll)
            val btnExport = findViewById<Button>(R.id.btnExport)
            val rvStickers = findViewById<RecyclerView>(R.id.rvStickers)
            val tvCount = findViewById<TextView>(R.id.tvCount)
            progressBar = findViewById(R.id.progressBar)

            adapter = StickerAdapter(stickerList) { count ->
                runOnUiThread {
                    tvCount.text = "$count/30 seleccionados"
                }
            }
            rvStickers.layoutManager = GridLayoutManager(this, 3)
            rvStickers.adapter = adapter

            btnSearch.setOnClickListener {
                var packName = etPackName.text.toString().trim()
                if (packName.isEmpty()) {
                    Toast.makeText(this, "Ingresa el nombre del pack", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (packName.contains("t.me/addstickers/")) {
                    packName = packName.substringAfterLast("/")
                }
                progressBar.visibility = View.VISIBLE
                fetchStickerPack(packName)
            }

            var allSelected = false
            btnSelectAll.setOnClickListener {
                allSelected = !allSelected
                adapter.selectAll(allSelected)
                btnSelectAll.text = if (allSelected) "Deseleccionar todo" else "Seleccionar todo"
            }

            btnExport.setOnClickListener {
                val selected = adapter.getSelected()
                if (selected.isEmpty()) {
                    Toast.makeText(this, "Selecciona al menos un sticker", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                if (selected.size < 3) {
                    Toast.makeText(this, "Selecciona al menos 3 stickers", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                var packName = etPackName.text.toString().trim()
                if (packName.contains("t.me/addstickers/")) {
                    packName = packName.substringAfterLast("/")
                }

                // Los identificadores en minúsculas previenen fallos de mapeo en URIs
                val finalPackName = packName.lowercase()

                progressBar.visibility = View.VISIBLE

                CoroutineScope(Dispatchers.Main).launch {
                    val result = StickerExporter.prepareExport(this@MainActivity, finalPackName, selected)
                    progressBar.visibility = View.GONE

                    result.fold(
                        onSuccess = { intent ->
                            // Intentamos abrir la ventana nativa de adición de WhatsApp
                            try {
                                startActivityForResult(intent, EXPORT_REQUEST_CODE)
                            } catch (e: Exception) {
                                android.util.Log.e("LAUNCH_ERROR", "Fallo al ejecutar startActivityForResult", e)
                                Toast.makeText(this@MainActivity, "Error al abrir WhatsApp: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onFailure = { e ->
                            Toast.makeText(this@MainActivity, "Error preparando archivos: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            try {
                val whatsappUri = Uri.Builder()
                    .scheme("content")
                    .authority("com.whatsapp.provider.sticker_whitelist_check")
                    .appendPath("is_whitelisted")
                    .appendQueryParameter("authority", "io.github.sebgh0.stickerexporter.stickercontentprovider")
                    .appendQueryParameter("identifier", "hcnone_art")
                    .build()
                val cursor = contentResolver.query(whatsappUri, null, null, null, null)
                android.util.Log.d("WS_WHITELIST", "cursor: $cursor, count: ${cursor?.count}")
                if (cursor != null && cursor.moveToFirst()) {
                    val result = cursor.getInt(cursor.getColumnIndexOrThrow("result"))
                    android.util.Log.d("WS_WHITELIST", "whitelisted: $result")
                }
                cursor?.close()
            } catch (e: Exception) {
                android.util.Log.e("WS_WHITELIST", "error: ${e.message}")
            }

            val providerInfo = packageManager.resolveContentProvider(
                "io.github.sebgh0.stickerexporter.stickercontentprovider", 0
            )
            android.util.Log.d("PROVIDER_RESOLVE", "providerInfo: $providerInfo")
        }

        override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
            super.onActivityResult(requestCode, resultCode, data)
            if (requestCode == EXPORT_REQUEST_CODE) {
                if (resultCode == RESULT_CANCELED) {
                    val error = data?.getStringExtra("validation_error")
                    android.util.Log.e("WHATSAPP_ERROR", "WhatsApp rechazó el pack. Razón: $error")
                    Toast.makeText(this, "Error de validación de WS: $error", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(this, "Pack agregado exitosamente!", Toast.LENGTH_LONG).show()
                }
            }
        }

        private fun fetchStickerPack(packName: String) {
            val t = tokenManager.getToken() ?: ""
            val url = "https://api.telegram.org/bot$t/getStickerSet?name=$packName"

            val request = Request.Builder().url(url).build()

            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = response.body?.string()
                    val json = JSONObject(body ?: "")
                    if (!json.getBoolean("ok")) {
                        runOnUiThread {
                            progressBar.visibility = View.GONE
                            Toast.makeText(this@MainActivity, "Pack no encontrado", Toast.LENGTH_SHORT).show()
                        }
                        return
                    }

                    val stickers = json.getJSONObject("result").getJSONArray("stickers")
                    val tempList = mutableListOf<StickerAdapter.StickerItem>()
                    val completed = AtomicInteger(0)


                    var validCount = 0

                    for (i in 0 until stickers.length()) {

                        val sticker = stickers.getJSONObject(i)

                        if (sticker.optBoolean("is_animated") ||
                            sticker.optBoolean("is_video")) {
                            continue
                        }

                        validCount++

                        val fileId = sticker.getString("file_id")
                        fetchFilePath(fileId, tempList, validCount, completed)
                    }
                }
            })
        }

        private fun fetchFilePath(
            fileId: String,
            tempList: MutableList<StickerAdapter.StickerItem>,
            total: Int,
            completed: AtomicInteger
        ) {
            val t = tokenManager.getToken() ?: ""
            val url = "https://api.telegram.org/bot$t/getFile?file_id=$fileId"
            val request = Request.Builder().url(url).build()

            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {}

                override fun onResponse(call: Call, response: Response) {
                    val body = response.body?.string()
                    val json = JSONObject(body ?: "")
                    if (json.getBoolean("ok")) {
                        val filePath = json.getJSONObject("result").getString("file_path")
                        val downloadUrl = "https://api.telegram.org/file/bot$t/$filePath"

                        synchronized(tempList) {
                            tempList.add(StickerAdapter.StickerItem(fileId, downloadUrl))

                            if (completed.incrementAndGet() == total) {
                                runOnUiThread {
                                    stickerList.clear()
                                    stickerList.addAll(tempList)
                                    adapter.notifyDataSetChanged()
                                    progressBar.visibility = View.GONE
                                    Toast.makeText(this@MainActivity, "$total stickers cargados", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                }
            })
        }
    }