package app.yanhe.fireworks.content

import android.content.res.AssetManager
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal object R3Package {
    const val modelSize = 1202490336L
    const val modelHash = "adf6e3034736dfd2de31ff3bebc56208b028c0baba216f764a3a2530f21e0387"
    const val fileName = "yanhe-r3.gguf"
    const val asset = "director/yanhe-r3.zip"
    private val lock = Mutex()

    suspend fun install(dir: File, assets: AssetManager, progress: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val context = currentCoroutineContext()
                val target = File(dir, fileName)
                File(dir, "$fileName.tmp").delete()
                // RC8 used this exact name for incomplete GitHub downloads.
                File(dir, "yanhe-r3.zip.part").delete()
                check(dir.usableSpace >= modelSize + 96_000_000L) { "存储空间不足，请预留 1.3 GB 再试" }
                assets.open(asset, AssetManager.ACCESS_STREAMING).use { stream ->
                    ModelArchive(modelSize, modelHash).extract(stream, target, { context.ensureActive() }, progress)
                }
            }
        }
}

// The signed APK holds a stored ZIP. Inflate only its first, fixed-name entry
// directly to the destination filesystem. Never materialize a second ZIP.
internal class ModelArchive(private val outputBytes: Long, private val outputHash: String) {
    fun extract(source: InputStream, target: File, active: () -> Unit, progress: (String) -> Unit) {
        val temp = File(target.parentFile, target.name + ".tmp")
        try {
            ZipInputStream(source.buffered(256 * 1024)).use { input ->
                val entry = requireNotNull(input.nextEntry) { "内置模型为空" }
                require(entry.name == R3Package.fileName) { "安装包中缺少内置模型" }
                require(entry.size == -1L || entry.size == outputBytes) { "解压大小不符" }
                val digest = MessageDigest.getInstance("SHA-256")
                temp.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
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
                            progress("离线解压并校验 · $percent%")
                            last = percent
                        }
                    }
                    check(total == outputBytes && digest.digest().joinToString("") { "%02x".format(it) } == outputHash) {
                        "内置模型校验失败，请重新安装应用"
                    }
                    out.fd.sync()
                }
            }
            active()
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            temp.delete()
        }
    }
}
