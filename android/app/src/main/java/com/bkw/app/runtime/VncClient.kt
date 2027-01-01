package com.bkw.app.runtime

import android.graphics.Bitmap
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread

/**
 * 极简 VNC（RFB 3.8 / 3.3）客户端：只协商 Raw 编码，用于连接本机回环上的 Xvnc。
 * 不处理密码认证（本机回环且服务端 -SecurityTypes None）。
 */
class VncClient(private val host: String, private val port: Int) {

    interface Listener {
        fun onConnected(width: Int, height: Int)
        fun onFrame(bitmap: Bitmap)
        fun onState(message: String, fatal: Boolean)
    }

    @Volatile
    var bitmap: Bitmap? = null
        private set

    /** 光标当前位置（帧缓冲像素坐标），由触摸滑动累积维护。 */
    @Volatile
    var cursorX = 0
        private set

    @Volatile
    var cursorY = 0
        private set

    /** 服务端帧缓冲尺寸，连接成功前为 0。 */
    @Volatile
    var frameWidth = 0
        private set

    @Volatile
    var frameHeight = 0
        private set

    private var cursorFx = 0f
    private var cursorFy = 0f

    @Volatile
    private var closed = false

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var out: OutputStream? = null

    private val writeLock = Any()
    private var worker: Thread? = null

    /** 所有 socket 写入都走这个单线程：UI 线程直接写会抛 NetworkOnMainThreadException。 */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** 点击需要按下与抬起之间留间隔，单独排队，避免拖慢移动事件。 */
    private val clicks = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** 滚轮事件单独排队。 */
    private val scrolls = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun start(listener: Listener) {
        if (worker != null) return
        worker = thread(start = true, name = "bkw-vnc") { loop(listener) }
    }

    fun close() {
        closed = true
        runCatching { socket?.close() }
        socket = null
        out = null
        runCatching { writer.shutdownNow() }
        runCatching { clicks.shutdownNow() }
        runCatching { scrolls.shutdownNow() }
    }

    private fun loop(listener: Listener) {
        var everConnected = false
        var attempt = 0
        while (!closed) {
            val s = Socket()
            try {
                s.connect(InetSocketAddress(host, port), 800)
                s.tcpNoDelay = true
                socket = s
                everConnected = true
                attempt = 0
                serve(s, listener)
                runCatching { s.close() }
                if (closed) return
                // 服务端主动断开（比如桌面会话被重建），尝试重连
                attempt++
                if (attempt > 20) {
                    listener.onState("桌面连接已断开", true)
                    return
                }
                listener.onState("桌面连接已断开，正在重连…", false)
                sleep(400)
            } catch (e: ConnectException) {
                runCatching { s.close() }
                if (closed) return
                attempt++
                if (attempt > 45) {
                    listener.onState("无法连接桌面（端口 $port）", true)
                    return
                }
                sleep(400)
            } catch (e: IOException) {
                runCatching { s.close() }
                if (closed) return
                attempt++
                if (everConnected) {
                    // 已连接过说明桌面之前是好的，多半是会话重建中，重试几轮再说
                    if (attempt > 20) {
                        listener.onState("桌面连接已断开", true)
                        return
                    }
                    listener.onState("连接中断，正在重连…", false)
                    sleep(400)
                } else {
                    listener.onState("无法连接桌面：${e.message ?: "连接失败"}", true)
                    return
                }
            } catch (e: Exception) {
                runCatching { s.close() }
                if (closed) return
                listener.onState("桌面连接失败：${e.message ?: "未知错误"}", true)
                return
            } finally {
                runCatching { out?.flush() }
            }
        }
    }

    private fun serve(s: Socket, listener: Listener) {
        val input = BufferedInputStream(s.getInputStream(), 64 * 1024)
        val output = BufferedOutputStream(s.getOutputStream(), 16 * 1024)
        out = output

        // 版本协商
        val serverVersion = ByteArray(12)
        readFully(input, serverVersion, 0, 12)
        val version = String(serverVersion, Charsets.US_ASCII)
        if (!version.startsWith("RFB ")) throw IOException("不是 VNC 服务")
        val minor = version.substring(8, 11).trim().toIntOrNull() ?: 8

        if (minor >= 8) {
            writeMsg("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
            val count = input.read()
            if (count <= 0) throw IOException("服务端拒绝连接")
            val types = ByteArray(count)
            readFully(input, types, 0, count)
            if (types.none { it.toInt() == 1 }) throw IOException("VNC 服务要求密码认证，暂不支持")
            writeMsg(byteArrayOf(1))
            val result = readU32(input)
            if (result != 0L) throw IOException("VNC 认证失败")
        } else {
            writeMsg("RFB 003.003\n".toByteArray(Charsets.US_ASCII))
            val sec = readU32(input)
            if (sec != 1L) throw IOException("VNC 服务要求密码认证，暂不支持")
        }

        // ClientInit：共享连接
        writeMsg(byteArrayOf(1))

        // ServerInit
        var width = readU16(input)
        var height = readU16(input)
        if (width <= 0 || height <= 0 || width > 4096 || height > 4096) {
            throw IOException("分辨率不受支持：${width}x$height")
        }
        readFully(input, ByteArray(16), 0, 16)
        val nameLen = readU32(input).toInt()
        if (nameLen > 0) readFully(input, ByteArray(nameLen), 0, nameLen)

        // 要求 32bpp 小端 XRGB，解码时可直接拼成 ARGB_8888
        writeMsg(
            byteArrayOf(
                0, 0, 0, 0,
                32, 24, 0, 1,
                0, -1, 0, -1, 0, -1,
                16, 8, 0,
                0, 0, 0,
            )
        )
        // SetEncodings：Raw(0) + ExtendedDesktopSize(-308)，后者让桌面内改分辨率不断线
        run {
            val b = java.nio.ByteBuffer.allocate(4 + 8).order(java.nio.ByteOrder.BIG_ENDIAN)
            b.put(2).put(0).putShort(2).putInt(0).putInt(-308)
            writeMsg(b.array())
        }

        // 服务端像素是 B,G,R,X（小端 XRGB），和 ARGB_8888 的内存布局只差 alpha 字节，
        // 关掉 hasAlpha 后 alpha 字节被忽略，就能整块 memcpy + 批量解包，不用逐像素拼 int。
        var bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.setHasAlpha(false) }
        bitmap = bmp
        var rawBuf = ByteArray(0)
        var pxBuf = IntArray(0)
        frameWidth = width
        frameHeight = height
        // 初始把光标放到屏幕中央，并同步给服务端
        cursorFx = width / 2f
        cursorFy = height / 2f
        cursorX = width / 2
        cursorY = height / 2
        sendPointer(cursorX, cursorY, 0)
        listener.onConnected(width, height)

        var incremental = 0
        while (!closed) {
            val req = ByteArray(10)
            req[0] = 3
            req[1] = incremental.toByte()
            putU16(req, 2, 0)
            putU16(req, 4, 0)
            putU16(req, 6, width)
            putU16(req, 8, height)
            writeMsg(req)
            incremental = 1

            val type = input.read()
            if (type < 0) throw EOFException("桌面连接已关闭")
            when (type) {
                0 -> {
                    input.read()
                    val rects = readU16(input)
                    var dirty = false
                    repeat(rects) {
                        val x = readU16(input)
                        val y = readU16(input)
                        val w = readU16(input)
                        val h = readU16(input)
                        val enc = readU32(input).toInt()
                        when (enc) {
                            0 -> {
                                if (w > 0 && h > 0 && x + w <= width && y + h <= height) {
                                    val need = w * h * 4
                                    if (rawBuf.size < need) rawBuf = ByteArray(need)
                                    readFully(input, rawBuf, 0, need)
                                    if (x == 0 && y == 0 && w == width && h == height) {
                                        // 整屏：字节序正好是 BGRA 内存布局，直接 native 拷贝进 Bitmap
                                        bmp.copyPixelsFromBuffer(java.nio.ByteBuffer.wrap(rawBuf, 0, need))
                                    } else {
                                        // 局部：批量取 int（小端），setPixels 也是批量实现
                                        val n = w * h
                                        if (pxBuf.size < n) pxBuf = IntArray(n)
                                        java.nio.ByteBuffer.wrap(rawBuf, 0, need)
                                            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
                                            .asIntBuffer()
                                            .get(pxBuf, 0, n)
                                        bmp.setPixels(pxBuf, 0, w, x, y, w, h)
                                    }
                                    dirty = true
                                }
                            }
                            // ExtendedDesktopSize：桌面分辨率被改了，按新的尺寸重建帧缓冲
                            -308 -> {
                                // TigerVNC 的布局：4 字节小端屏数 + 每屏 16 字节
                                // （id 4B, x 2B, y 2B, w 2B, h 2B, flags 4B）
                                val cb = ByteArray(4)
                                readFully(input, cb, 0, 4)
                                val screens = (cb[0].toInt() and 0xFF) or
                                    ((cb[1].toInt() and 0xFF) shl 8) or
                                    ((cb[2].toInt() and 0xFF) shl 16) or
                                    ((cb[3].toInt() and 0xFF) shl 24)
                                var maxW = 0
                                var maxH = 0
                                repeat(screens.coerceIn(0, 16)) {
                                    readU32(input) // screen id
                                    val sx = readU16(input)
                                    val sy = readU16(input)
                                    val sw = readU16(input)
                                    val sh = readU16(input)
                                    readU32(input) // flags
                                    if (sx + sw > maxW) maxW = sx + sw
                                    if (sy + sh > maxH) maxH = sy + sh
                                }
                                if (maxW in 1..4096 && maxH in 1..4096 && (maxW != width || maxH != height)) {
                                    width = maxW
                                    height = maxH
                                    bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                                        .also { it.setHasAlpha(false) }
                                    bitmap = bmp
                                    frameWidth = width
                                    frameHeight = height
                                    cursorFx = cursorFx.coerceIn(0f, (width - 1).toFloat())
                                    cursorFy = cursorFy.coerceIn(0f, (height - 1).toFloat())
                                    cursorX = cursorFx.toInt()
                                    cursorY = cursorFy.toInt()
                                    // 下一轮请求整屏刷新
                                    incremental = 0
                                    listener.onConnected(width, height)
                                }
                            }
                            else -> throw IOException("收到不支持的编码 $enc")
                        }
                    }
                    if (dirty) listener.onFrame(bmp)
                }
                1 -> {
                    input.read()
                    readU16(input)
                    val n = readU16(input)
                    skipFully(input, n.toLong() * 6)
                }
                2 -> Unit
                3 -> {
                    readFully(input, ByteArray(3), 0, 3)
                    val len = readU32(input)
                    skipFully(input, len)
                }
                else -> throw IOException("未知的 VNC 消息类型 $type")
            }
        }
    }

    private fun writeMsg(msg: ByteArray) {
        writer.execute {
            val o = out
            if (o == null) return@execute
            synchronized(writeLock) {
                try {
                    o.write(msg)
                    o.flush()
                } catch (e: IOException) {
                    android.util.Log.w("BKW", "write failed: ${e.message}")
                }
            }
        }
    }

    /** 当前按住的鼠标按钮位（0=没按，1=左键）。拖拽时必须一直带着它。 */
    @Volatile
    private var buttonMask = 0

    /** 滑动屏幕时按相对位移移动鼠标光标。 */
    @Synchronized
    fun moveCursorBy(dx: Float, dy: Float) {
        val w = frameWidth
        val h = frameHeight
        if (w <= 0 || h <= 0) return
        cursorFx = (cursorFx + dx).coerceIn(0f, (w - 1).toFloat())
        cursorFy = (cursorFy + dy).coerceIn(0f, (h - 1).toFloat())
        val nx = cursorFx.toInt()
        val ny = cursorFy.toInt()
        if (nx == cursorX && ny == cursorY) return
        cursorX = nx
        cursorY = ny
        // 关键：必须带上当前按住的按钮，否则拖拽过程中左键会被这一帧松开
        sendPointer(nx, ny, buttonMask)
    }

    /** 外部鼠标：把 VNC 光标直接定位到帧缓冲的绝对坐标。 */
    @Synchronized
    fun moveCursorTo(x: Int, y: Int) {
        val w = frameWidth
        val h = frameHeight
        if (w <= 0 || h <= 0) return
        val nx = x.coerceIn(0, w - 1)
        val ny = y.coerceIn(0, h - 1)
        if (nx == cursorX && ny == cursorY) return
        cursorFx = nx.toFloat()
        cursorFy = ny.toFloat()
        cursorX = nx
        cursorY = ny
        sendPointer(nx, ny, buttonMask)
    }

    /** 外部鼠标按键按下：mask 1=左 2=中 4=右。 */
    fun buttonDown(mask: Int) {
        buttonMask = mask
        sendPointer(cursorX, cursorY, mask)
    }

    /** 外部鼠标按键抬起：所有按钮松开。 */
    fun buttonUp() {
        buttonMask = 0
        sendPointer(cursorX, cursorY, 0)
    }

    /** 轻点屏幕 = 鼠标左键单击。 */
    fun leftClick() = click(1)

    /** 侧边右键按钮 = 鼠标右键单击（RFB buttonMask bit2）。 */
    fun rightClick() = click(4)

    /** 长按进入拖拽：按住左键不放（后续 moveCursorBy 会保持按住）。 */
    fun leftDown() {
        buttonDown(1)
    }

    /** 拖拽结束：松开左键。 */
    fun leftUp() {
        buttonUp()
    }

    /** 双指上下滑 = 滚轮（bit3 上滚 / bit4 下滚）。 */
    fun scroll(up: Boolean) {
        if (frameWidth <= 0) return
        val mask = if (up) 8 else 16
        scrolls.execute {
            sendPointer(cursorX, cursorY, mask)
            sendPointer(cursorX, cursorY, 0)
        }
    }

    /** 按下与抬起之间留一点间隔，X 客户端才能识别成一次点击而不是被合并。 */
    private fun click(mask: Int) {
        if (frameWidth <= 0) return
        val x = cursorX
        val y = cursorY
        clicks.execute {
            sendPointer(x, y, mask)
            try {
                Thread.sleep(45)
            } catch (_: InterruptedException) {
            }
            sendPointer(x, y, 0)
        }
    }

    /**
     * 打开应用列表。
     * Dock 底部的九宫格按钮在 proot + 软件渲染下经常点不动（点击被吞），
     * 这里直接发 GNOME 的 Super+A 快捷键，走 shell 的 keybinding，稳得多。
     */
    fun openAppGrid() {
        if (frameWidth <= 0) return
        clicks.execute {
            sendKey(0xFFEB, true)   // Super_L 按下
            try {
                Thread.sleep(40)
            } catch (_: InterruptedException) {
            }
            sendKey(0x0061, true)   // a 按下
            sendKey(0x0061, false)  // a 抬起
            sendKey(0xFFEB, false)  // Super_L 抬起
        }
    }

    fun sendPointer(x: Int, y: Int, buttonMask: Int) {
        val cx = x.coerceIn(0, (frameWidth - 1).coerceAtLeast(0))
        val cy = y.coerceIn(0, (frameHeight - 1).coerceAtLeast(0))
        writeMsg(
            byteArrayOf(
                5,
                (buttonMask and 0xFF).toByte(),
                (cx shr 8).toByte(), cx.toByte(),
                (cy shr 8).toByte(), cy.toByte(),
            )
        )
    }

    fun sendKey(keysym: Int, down: Boolean) {
        writeMsg(
            byteArrayOf(
                4,
                if (down) 1 else 0,
                0, 0,
                (keysym ushr 24).toByte(),
                (keysym ushr 16).toByte(),
                (keysym ushr 8).toByte(),
                keysym.toByte(),
            )
        )
    }

    private fun sleep(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
        }
    }

    private companion object {
        fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int) {
            var pos = off
            val end = off + len
            while (pos < end) {
                val n = input.read(buf, pos, end - pos)
                if (n < 0) throw EOFException("VNC 数据意外结束")
                pos += n
            }
        }

        fun readU16(input: InputStream): Int {
            val b = ByteArray(2)
            readFully(input, b, 0, 2)
            return ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)
        }

        fun readU32(input: InputStream): Long {
            val b = ByteArray(4)
            readFully(input, b, 0, 4)
            return ((b[0].toLong() and 0xFF) shl 24) or
                ((b[1].toLong() and 0xFF) shl 16) or
                ((b[2].toLong() and 0xFF) shl 8) or
                (b[3].toLong() and 0xFF)
        }

        fun putU16(buf: ByteArray, off: Int, v: Int) {
            buf[off] = (v ushr 8).toByte()
            buf[off + 1] = v.toByte()
        }

        fun skipFully(input: InputStream, count: Long) {
            var remaining = count
            val buf = ByteArray(8 * 1024)
            while (remaining > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                if (n < 0) throw EOFException("VNC 数据意外结束")
                remaining -= n
            }
        }
    }
}
