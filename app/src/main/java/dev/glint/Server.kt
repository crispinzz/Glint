package dev.glint

import android.os.IBinder
import android.os.Parcel
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Privileged helper. Not started by the app: started once over ADB with
 *
 *   adb shell "nohup app_process -Djava.class.path=$(pm path dev.glint | cut -d: -f2) /system/bin dev.glint.Server >/dev/null 2>&1 &"
 *
 * It runs as the `shell` user (the same privilege Shizuku borrows), which may call
 * `miui.lights.ILightsManager`. It listens on 127.0.0.1:[PORT] for one-line commands:
 *
 *   <token> 4 <color> <flashMode> <onMs> <offMs> <styleType>   -> setCustomLight
 *   <token> 2 <color> <styleType>                               -> setColorCommon
 *   <token> ping
 *
 * The token is written to [TOKEN_FILE] (readable by the app, not listable by other apps).
 */
object Server {
    const val PORT = 47_321
    const val TOKEN_FILE = "/data/local/tmp/glint.token"
    private const val DESCRIPTOR = "miui.lights.ILightsManager"
    private const val PKG = "com.android.camera"

    @JvmStatic
    fun main(args: Array<String>) {
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        File(TOKEN_FILE).apply { writeText(token); setReadable(true, false) }

        val lights = getService(DESCRIPTOR) ?: run {
            System.err.println("Glint: $DESCRIPTOR not found"); return
        }
        val server = try {
            ServerSocket(PORT, 8, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            System.err.println("Glint: already running? ${e.message}"); return
        }
        println("Glint server listening on $PORT")
        while (true) {
            val s = server.accept()
            thread(isDaemon = true) { serve(s, lights, token) }
        }
    }

    private fun getService(name: String): IBinder? {
        val sm = Class.forName("android.os.ServiceManager")
        return sm.getMethod("getService", String::class.java).invoke(null, name) as IBinder?
    }

    private fun serve(s: Socket, lights: IBinder, token: String) = s.use {
        val input = it.getInputStream().bufferedReader()
        val out = it.getOutputStream().bufferedWriter()
        while (true) {
            val line = input.readLine() ?: break
            val p = line.trim().split(' ')
            val reply = if (p.firstOrNull() != token) "denied" else try {
                when (p.getOrNull(1)) {
                    "ping" -> "ok"
                    "4" -> call(lights, 4) {
                        writeInt(p[2].toInt()); writeInt(p[3].toInt()); writeInt(p[4].toInt())
                        writeInt(p[5].toInt()); writeInt(0); writeString(PKG)
                        writeInt(p[6].toInt()); writeInt(0)
                    }
                    "2" -> call(lights, 2) {
                        writeInt(p[2].toInt()); writeString(PKG); writeInt(p[3].toInt()); writeInt(0)
                    }
                    else -> "bad"
                }
            } catch (e: Exception) { "err ${e.message}" }
            out.write(reply); out.newLine(); out.flush()
        }
    }

    private fun call(b: IBinder, code: Int, write: Parcel.() -> Unit): String {
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(DESCRIPTOR); data.write()
            b.transact(code, data, reply, 0); reply.readException()
            return "ok"
        } finally { data.recycle(); reply.recycle() }
    }
}
