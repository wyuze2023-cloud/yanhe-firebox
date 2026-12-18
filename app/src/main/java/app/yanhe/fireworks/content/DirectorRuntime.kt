package app.yanhe.fireworks.content

import android.content.Context
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal object DirectorRuntime {
    private const val hash = "cd70221bebaee0503e0f6717e174250cd7825aa88438b3aabec9ad55731d9bb1"
    fun modelDir(context: Context) = context.getExternalFilesDir(null) ?: context.filesDir
    fun hasR3(context: Context) = File(modelDir(context), R3Package.fileName).length() == R3Package.modelSize
    private val serial = Mutex()
    private var verified: Pair<String,Long>? = null

    fun installed(context: Context) = File(context.applicationInfo.nativeLibraryDir,"libdirector.so").isFile
    fun hasHtp(context: Context) = File(context.applicationInfo.nativeLibraryDir,"libggml-hexagon.so").isFile

    suspend fun generate(context: Context, text: String, htp: Boolean, trained: Boolean): String =
        withContext(Dispatchers.IO) {
            serial.withLock {
                val dir = context.applicationInfo.nativeLibraryDir
                val model = File(modelDir(context), if (trained) R3Package.fileName else "model.gguf")
                val size = if (trained) R3Package.modelSize else 1214873856L
                val expected = if (trained) R3Package.modelHash else hash
                val protocol = if (trained) "show-v2" else "show"
                require(model.length() == size) { "缺少完整模型，请导入 ${model.name}" }
                val stamp = model.absolutePath to model.lastModified()
                if (verified != stamp) {
                    val digest = MessageDigest.getInstance("SHA-256")
                    model.inputStream().use { stream ->
                        val buffer = ByteArray(1024*1024)
                        while (true) {
                            ensureActive()
                            val n = stream.read(buffer)
                            if (n < 0) break
                            digest.update(buffer,0,n)
                        }
                    }
                    require(digest.digest().joinToString("") { "%02x".format(it) } == expected) { "模型文件校验失败" }
                    verified = stamp
                }
                fun asset(file: String) = context.assets.open("director/$file").bufferedReader().use { it.readText().trim() }
                require("<|" !in text && '\u0000' !in text)
                val user = text
                val prompt = "<|im_start|>system\n${asset("$protocol.txt")}<|im_end|>\n" +
                    "<|im_start|>user\n$user<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"
                val builder = ProcessBuilder("$dir/libdirector.so", "-m", model.path,
                    "-c","1024","-n","80","-t","4","--temp","0","--seed","42",
                    "--no-conversation","--no-display-prompt","--no-warmup","--simple-io",
                    "--device",if (htp) "HTP0" else "none","-ngl",if (htp) "99" else "0",
                    "--grammar",asset("$protocol.gbnf"),"-p",prompt)
                // Keep discovery of the ARM CPU backends inside the APK native library directory.
                builder.directory(File(dir))
                builder.environment()["LD_LIBRARY_PATH"] = dir
                builder.environment()["ADSP_LIBRARY_PATH"] = "$dir;/vendor/lib/rfsa/adsp;/dsp"
                val start = SystemClock.elapsedRealtime()
                val proc = builder.start()
                try {
                    proc.outputStream.close()
                    val output = async { proc.inputStream.bufferedReader().use { it.readText() } }
                    val logs = async {
                        proc.errorStream.bufferedReader().useLines { lines ->
                            lines.filter { "offloaded" in it || "model buffer size" in it || "eval time" in it }
                                .forEach { Log.i("YanheDirector", it.take(220)) }
                        }
                    }
                    withTimeout(60000) {
                        while (proc.isAlive) delay(40)
                    }
                    logs.await()
                    Log.i("YanheDirector","requestedHTP=$htp exit=${proc.exitValue()} ms=${SystemClock.elapsedRealtime()-start}")
                    require(proc.exitValue() == 0) { if (htp) "HTP 不可用，请切换 CPU" else "本地推理启动失败" }
                    output.await().trim().removeSuffix("[end of text]").trim()
                } finally {
                    if (proc.isAlive) proc.destroyForcibly()
                }
            }
        }
}
