package com.avsessisozx.motorota

import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Testler için küçük HTTP sunucusu: yol → (içerik) veya (yönlendirme adresi).
 * Büyük dosyalar GitHub'daki gerçek dosyalara 302 ile yönlendirilir.
 */
class SahteSunucu(private val yollar: Map<String, Pair<String?, String?>>) : AutoCloseable {
    private val soket = ServerSocket(0)
    val adres = "http://127.0.0.1:${soket.localPort}"

    init {
        thread(isDaemon = true) {
            while (!soket.isClosed) {
                val s = runCatching { soket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { cevapla(s) }
            }
        }
    }

    private fun cevapla(s: Socket) =
        s.use {
            val satir = it.getInputStream().bufferedReader().readLine() ?: return
            val yol = satir.split(" ").getOrNull(1) ?: "/"
            val out = it.getOutputStream()
            val k = yollar[yol]
            val cevap =
                when {
                    k == null -> "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    k.second != null -> "HTTP/1.1 302 Found\r\nLocation: ${k.second}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    else -> {
                        val govde = k.first!!.toByteArray()
                        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${govde.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        out.write(govde)
                        out.flush()
                        return
                    }
                }
            out.write(cevap.toByteArray())
            out.flush()
        }

    override fun close() = soket.close()
}
