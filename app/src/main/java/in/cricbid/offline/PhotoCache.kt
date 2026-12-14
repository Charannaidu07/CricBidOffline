package `in`.cricbid.offline

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

object PhotoCache {
    private val memCache = LruCache<String, Bitmap>(140)
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val executor = Executors.newFixedThreadPool(4)
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun safeFileName(name: String): String =
        name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_') + ".jpg"

    private fun photoFile(ctx: Context, name: String): File {
        val dir = File(ctx.filesDir, "player_photos")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, safeFileName(name))
    }

    fun getCachedBitmap(ctx: Context, name: String): Bitmap? {
        memCache.get(name)?.let { return it }
        val f = photoFile(ctx, name)
        if (f.exists() && f.length() > 500L) {
            val bmp = BitmapFactory.decodeFile(f.absolutePath)
            if (bmp != null) {
                memCache.put(name, bmp)
                return bmp
            }
        }
        return null
    }

    fun cachedCount(ctx: Context, players: JSONArray): Int {
        val dir = File(ctx.filesDir, "player_photos")
        if (!dir.exists()) return 0
        var c = 0
        for (i in 0 until players.length()) {
            val name = players.getJSONObject(i).optString("name")
            if (File(dir, safeFileName(name)).exists()) c++
        }
        return c
    }

    fun loadAsync(ctx: Context, name: String, onLoaded: (Bitmap) -> Unit) {
        getCachedBitmap(ctx, name)?.let {
            onLoaded(it)
            return
        }
        if (failed.contains(name) || !inFlight.add(name)) return
        val appCtx = ctx.applicationContext
        executor.execute {
            try {
                val bmp = fetchAndSaveSync(appCtx, name)
                if (bmp != null) {
                    mainHandler.post { onLoaded(bmp) }
                } else {
                    failed.add(name)
                }
            } catch (_: Throwable) {
                failed.add(name)
            } finally {
                inFlight.remove(name)
            }
        }
    }

    fun preloadAll(ctx: Context, players: JSONArray, onProgress: (done: Int, total: Int, hits: Int) -> Unit, onComplete: (hits: Int) -> Unit) {
        val appCtx = ctx.applicationContext
        val total = players.length()
        executor.execute {
            var hits = 0
            for (i in 0 until total) {
                val name = players.getJSONObject(i).optString("name")
                val existing = getCachedBitmap(appCtx, name)
                if (existing != null) {
                    hits++
                } else {
                    failed.remove(name)
                    if (fetchAndSaveSync(appCtx, name) != null) hits++
                }
                if (i % 5 == 0 || i == total - 1) {
                    val d = i + 1
                    val h = hits
                    mainHandler.post { onProgress(d, total, h) }
                }
            }
            val finalHits = hits
            mainHandler.post { onComplete(finalHits) }
        }
    }

    private fun fetchAndSaveSync(ctx: Context, name: String): Bitmap? {
        val candidates = listOf(
            "${name} (cricketer)",
            name
        )
        for (title in candidates) {
            val encoded = URLEncoder.encode(title.replace(" ", "_"), "UTF-8").replace("+", "%20")
            val json = httpGetText("https://en.wikipedia.org/api/rest_v1/page/summary/$encoded") ?: continue
            val obj = runCatching { JSONObject(json) }.getOrNull() ?: continue
            val desc = (obj.optString("description") + " " + obj.optString("extract")).lowercase()
            if (!desc.contains("cricket") && !desc.contains("ipl") && !desc.contains("bowler") && !desc.contains("batsman")) {
                continue
            }
            val thumbUrl = obj.optJSONObject("thumbnail")?.optString("source")
                ?: obj.optJSONObject("originalimage")?.optString("source")
                ?: continue
            if (thumbUrl.isBlank()) continue
            val bytes = httpGetBytes(thumbUrl) ?: continue
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: continue
            runCatching {
                photoFile(ctx, name).writeBytes(bytes)
            }
            memCache.put(name, bmp)
            return bmp
        }
        return null
    }

    private fun httpGetText(urlStr: String): String? {
        val bytes = httpGetBytes(urlStr) ?: return null
        return bytes.toString(Charsets.UTF_8)
    }

    private fun httpGetBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 4500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "CricBidOffline/4.0 (Android IPL Auction App)")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else null
        } catch (_: Throwable) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}
