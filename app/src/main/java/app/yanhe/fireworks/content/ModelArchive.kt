package app.yanhe.fireworks.content

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object R3Package {
    const val modelSize = 1202490336L
    const val modelHash = "adf6e3034736dfd2de31ff3bebc56208b028c0baba216f764a3a2530f21e0387"
    const val zipSize = 1148903001L
    const val chunkSize = 64 * 1024 * 1024
    const val fileName = "yanhe-r3.gguf"
    private const val url = "https://github.com/wyuze2023-cloud/yanhe-firebox/releases/download/v1.1.0-rc4/"
    private val lock = Mutex()

    suspend fun install(dir: File, hashes: List<String>, progress: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val local = File(dir, "yanhe-r3.zip")
                val offline = local.exists()
                val zip = if (offline) local else File(dir, "yanhe-r3.zip.part")
                val target = File(dir, fileName)
                val context = currentCoroutineContext()
                val archive = ModelArchive(zipSize, chunkSize, hashes, modelSize, modelHash)
                File(dir, fileName + ".tmp").delete()
                val required = modelSize + zipSize - zip.length().coerceAtMost(zipSize) + 96_000_000L
                check(dir.usableSpace >= required) { "存储空间不足，请预留 2.5 GB 再试" }
                archive.prepare(zip, offline, { context.ensureActive() }, progress) { index, consume ->
                    val name = "yanhe-r3.zip." + (index + 1).toString().padStart(3, '0')
                    val connection = URL(url + name).openConnection() as HttpsURLConnection
                    try {
                        connection.connectTimeout = 15000
                        connection.readTimeout = 20000
                        connection.setRequestProperty("Accept-Encoding", "identity")
                        connection.setRequestProperty("User-Agent", "Yanhe-Model/1.1")
                        if (connection.responseCode != 200) throw IOException("HTTP " + connection.responseCode)
                        connection.inputStream.buffered(128 * 1024).use(consume)
                    } finally {
                        connection.disconnect()
                    }
                }
                archive.extract(zip, target, { context.ensureActive() }, progress)
                if (!offline) zip.delete()
            }
        }
}

// The signed APK pins each segment and the final GGUF. Never extract a path supplied by a ZIP.
internal class ModelArchive(
    private val bytes: Long, private val chunk: Int, private val hashes: List<String>,
    private val outputBytes: Long, private val outputHash: String
) {
    init {
        require(bytes > 0 && chunk > 0 && hashes.size.toLong() == (bytes - 1) / chunk + 1)
        require(hashes.all { it.matches(Regex("[0-9a-f]{64}")) })
    }

    fun prepare(zip: File, offline: Boolean, active: () -> Unit, progress: (String) -> Unit,
                download: (Int, (InputStream) -> Unit) -> Unit) {
        if (offline) require(zip.length() == bytes) { "本地 ZIP 大小不符，请更换或移走后重试" }
        val buf = ByteArray(256 * 1024)
        RandomAccessFile(zip, if (offline) "r" else "rw").use { file ->
            for ((i, expected) in hashes.withIndex()) {
                active()
                val from = i.toLong() * chunk
                val end = minOf(bytes, from + chunk)
                val digest = MessageDigest.getInstance("SHA-256")
                if (file.length() >= end) {
                    progress("校验压缩包 · ${i + 1}/${hashes.size}")
                    file.seek(from)
                    while (file.filePointer < end) {
                        active()
                        val n = minOf(buf.size.toLong(), end - file.filePointer).toInt()
                        file.readFully(buf, 0, n)
                        digest.update(buf, 0, n)
                    }
                    if (digest.hex() == expected) continue
                    require(!offline) { "本地 ZIP 校验失败，请更换或移走后重试" }
                }
                file.setLength(from)
                file.seek(from)
                var last = -1L
                download(i) { input ->
                    while (file.filePointer < end) {
                        active()
                        val percent = file.filePointer * 100 / bytes
                        if (percent != last) {
                            progress("下载 AI 编排 · $percent%")
                            last = percent
                        }
                        val n = input.read(buf, 0, minOf(buf.size.toLong(), end - file.filePointer).toInt())
                        if (n < 0) throw IOException("Incomplete download")
                        file.write(buf, 0, n)
                        digest.update(buf, 0, n)
                    }
                    if (input.read() != -1) throw IOException("Oversized download")
                }
                check(file.filePointer == end && digest.hex() == expected) { "分段校验失败，点安装重试" }
            }
            if (!offline) file.setLength(bytes)
        }
    }

    fun extract(zip: File, target: File, active: () -> Unit, progress: (String) -> Unit) {
        val temp = File(target.parentFile, target.name + ".tmp")
        try {
            ZipFile(zip).use { file ->
                val entry = requireNotNull(file.getEntry(R3Package.fileName)) { "压缩包中缺少模型" }
                require(entry.size == outputBytes) { "解压大小不符" }
                val digest = MessageDigest.getInstance("SHA-256")
                file.getInputStream(entry).use { input ->
                    temp.outputStream().use { out ->
                        val buf = ByteArray(512 * 1024)
                        var total = 0L
                        var last = -1L
                        while (true) {
                            active()
                            val n = input.read(buf)
                            if (n < 0) break
                            total += n
                            require(total <= outputBytes) { "解压大小超限" }
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                            val percent = total * 100 / outputBytes
                            if (percent != last) {
                                progress("解压并校验 · $percent%")
                                last = percent
                            }
                        }
                        check(total == outputBytes && digest.hex() == outputHash) { "模型校验失败，请重新安装" }
                        out.fd.sync()
                    }
                }
            }
            active()
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
    }

    private fun MessageDigest.hex() = digest().joinToString("") { "%02x".format(it) }
}
