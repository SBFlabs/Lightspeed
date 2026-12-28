package com.sbf.lightspeed.system

import android.content.Context
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

object PowerGrabHelper {

    fun findPowerDevice(): String? = "auto"

    private const val DAEMON_PATH = "/data/local/tmp/lsinputd"

    /**
     * Builds the Shizuku-shell command that stages and runs the daemon.
     * With `useLegacyPackaging = false` the .so is NOT extracted into lib/<abi>/, so the shell
     * (which cannot read app-private dirs) pulls it straight out of the world-readable base.apk.
     */
    private fun buildLaunchCommand(context: Context, devicePath: String): String {
        val nativeFile = java.io.File(context.applicationInfo.nativeLibraryDir, "liblsinputd.so")
        val abi = android.os.Build.SUPPORTED_ABIS.firstOrNull { it == "arm64-v8a" || it == "armeabi-v7a" }
            ?: "arm64-v8a"
        val apk = context.applicationInfo.sourceDir
        val stage = "rm -f $DAEMON_PATH; " +
            "{ cp '${nativeFile.absolutePath}' $DAEMON_PATH 2>/dev/null || " +
            "unzip -p '$apk' lib/$abi/liblsinputd.so > $DAEMON_PATH 2>/dev/null; }"
        return "$stage && [ -s $DAEMON_PATH ] && chmod 755 $DAEMON_PATH && exec $DAEMON_PATH $devicePath 3600"
    }

    fun start(context: Context): Process? {
        val devicePath = findPowerDevice()
        if (devicePath == null) {
            Log.w("PowerGrabHelper", "start: Aborting PowerGrabHelper start, no safe power device found")
            return null
        }
        val proc = ElevatedTaskCloser.execShizuku(buildLaunchCommand(context, devicePath)) ?: return null
        return InterceptingProcess(proc)
    }

    fun sendCommand(proc: Process?, command: String) {
        if (proc == null) return
        try {
            val os = proc.outputStream
            os.write("$command\n".toByteArray(Charsets.UTF_8))
            os.flush()
        } catch (e: IOException) {
            logSwallowed("PowerGrabHelper", "sendCommand", e)
        }
    }

    fun sendDown(proc: Process?) = sendCommand(proc, "DOWN")
    fun sendUp(proc: Process?) = sendCommand(proc, "UP")
    fun sendTap(proc: Process?) = sendCommand(proc, "TAP")
    fun sendBack(proc: Process?) = sendCommand(proc, "BACK")

    private class InterceptingProcess(private val original: Process) : Process() {
        private val wrappedStream by lazy { LoggingInputStream(original.inputStream) }
        override fun getOutputStream() = original.outputStream
        override fun getInputStream(): InputStream = wrappedStream
        override fun getErrorStream() = original.errorStream
        override fun waitFor() = original.waitFor()
        override fun exitValue() = original.exitValue()
        override fun destroy() = original.destroy()
    }

    private class LoggingInputStream(private val delegate: InputStream) : InputStream() {
        private val buffer = ByteArrayOutputStream()

        override fun read(): Int {
            val b = delegate.read()
            if (b != -1) {
                if (b == '\n'.code) {
                    processLine(buffer.toString("UTF-8"))
                    buffer.reset()
                } else if (b != '\r'.code) {
                    buffer.write(b)
                }
            } else if (buffer.size() > 0) {
                processLine(buffer.toString("UTF-8"))
                buffer.reset()
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val bytesRead = delegate.read(b, off, len)
            if (bytesRead > 0) {
                for (i in off until (off + bytesRead)) {
                    val byteVal = b[i].toInt() and 0xFF
                    if (byteVal == '\n'.code) {
                        processLine(buffer.toString("UTF-8"))
                        buffer.reset()
                    } else if (byteVal != '\r'.code) {
                        buffer.write(byteVal)
                    }
                }
            } else if (bytesRead == -1 && buffer.size() > 0) {
                processLine(buffer.toString("UTF-8"))
                buffer.reset()
            }
            return bytesRead
        }

        private fun processLine(line: String) {
            val trimmed = line.trim()
            if (trimmed.startsWith("LSINPUTD_DEV")) {
                Log.i("PowerGrabHelper", "findPowerDevice: Selected power device ${trimmed.removePrefix("LSINPUTD_DEV").trim()}")
            } else if (trimmed.startsWith("LSINPUTD_EXIT")) {
                Log.w("PowerGrabHelper", "findPowerDevice: No safe power input device found ($trimmed)")
            }
        }

        override fun close() {
            delegate.close()
        }
    }
}
