package com.hizli.iptv

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

data class Channel(val name: String, val url: String) {
    override fun toString() = name
}

object Net {
    // Tek istemci: bağlantılar yeniden kullanılır, kanal geçişi hızlanır
    val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}

object Playlist {
    var shown: List<Channel> = emptyList()
}

class MainActivity : Activity() {
    private var all: List<Channel> = emptyList()
    private lateinit var adapter: ArrayAdapter<Channel>
    private lateinit var status: TextView
    private lateinit var search: EditText
    private val cache by lazy { File(filesDir, "list.m3u") }
    private val prefs by lazy { getSharedPreferences("iptv", MODE_PRIVATE) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            fitsSystemWindows = true
        }
        val buttons = LinearLayout(this)
        buttons.addView(Button(this).apply { text = "Liste ekle"; setOnClickListener { askSource() } })
        buttons.addView(Button(this).apply { text = "Yenile"; setOnClickListener { download() } })
        search = EditText(this).apply { hint = "Kanal ara"; isSingleLine = true }
        status = TextView(this)
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, mutableListOf<Channel>())
        val list = ListView(this).apply { adapter = this@MainActivity.adapter }
        list.setOnItemClickListener { _, _, pos, _ ->
            Playlist.shown = List(adapter.count) { adapter.getItem(it)!! }
            startActivity(Intent(this, PlayerActivity::class.java).putExtra("pos", pos))
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = show()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        listOf(buttons, search, status, list).forEach { root.addView(it) }
        setContentView(root)

        if (cache.exists()) load() else askSource()
    }

    private fun show() {
        val tr = Locale("tr")
        val q = search.text.toString().lowercase(tr)
        adapter.clear()
        adapter.addAll(if (q.isEmpty()) all else all.filter { it.name.lowercase(tr).contains(q) })
    }

    private fun askSource() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 10, 40, 0) }
        fun field(h: String, key: String, type: Int = InputType.TYPE_TEXT_VARIATION_URI) =
            EditText(this).apply {
                hint = h
                inputType = InputType.TYPE_CLASS_TEXT or type
                setText(prefs.getString(key, ""))
                box.addView(this)
            }
        val url = field("M3U linki veya sunucu adresi", "url")
        val user = field("Kullanıcı adı (M3U linkinde boş)", "user")
        val pass = field("Şifre (M3U linkinde boş)", "pass", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        AlertDialog.Builder(this).setTitle("Liste ekle").setView(box)
            .setPositiveButton("Kaydet") { _, _ ->
                prefs.edit().putString("url", url.text.toString().trim())
                    .putString("user", user.text.toString().trim())
                    .putString("pass", pass.text.toString().trim()).apply()
                download()
            }
            .setNegativeButton("İptal", null).show()
    }

    private fun sourceUrl(): String {
        var url = prefs.getString("url", "")!!
        val user = prefs.getString("user", "")!!
        if (url.isNotEmpty() && !url.startsWith("http")) url = "http://$url"
        if (user.isEmpty()) return url
        // Xtream Codes girişi
        return "${url.trimEnd('/')}/get.php?username=${Uri.encode(user)}" +
            "&password=${Uri.encode(prefs.getString("pass", ""))}&type=m3u_plus&output=ts"
    }

    private fun download() {
        val url = sourceUrl()
        if (url.isEmpty()) return askSource()
        status.text = "İndiriliyor..."
        thread {
            val result = runCatching {
                Net.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    check(r.isSuccessful) { "Sunucu hatası ${r.code}" }
                    val tmp = File(filesDir, "list.tmp")
                    tmp.outputStream().use { r.body!!.byteStream().copyTo(it, 64 * 1024) }
                    check(parse(tmp).isNotEmpty()) { "Listede kanal bulunamadı" }
                    check(tmp.renameTo(cache)) { "Liste kaydedilemedi" }
                }
            }
            runOnUiThread {
                result.onSuccess { load() }
                    .onFailure { status.text = "Hata: ${it.message}" }
            }
        }
    }

    private fun load() {
        status.text = "Yükleniyor..."
        thread {
            val channels = runCatching { parse(cache) }.getOrDefault(emptyList())
            runOnUiThread {
                all = channels
                status.text = "${all.size} kanal"
                show()
            }
        }
    }

    private fun parse(file: File): List<Channel> {
        val out = ArrayList<Channel>()
        var name: String? = null
        file.useLines { lines ->
            for (raw in lines) {
                val line = raw.trim()
                if (line.startsWith("#EXTINF")) {
                    // Tırnak içindeki virgülleri atlayıp kanal adını al
                    name = line.substring(line.lastIndexOf('"') + 1).substringAfter(',').trim()
                } else if (line.isNotEmpty() && !line.startsWith("#") && name != null) {
                    out.add(Channel(name!!, line))
                    name = null
                }
            }
        }
        return out
    }
}
