package jp.poc.gnssvio.util

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import java.io.ByteArrayOutputStream

object YuvJpeg {
    /** YUV_420_888 の Image を NV21 配列にコピーする（Image を close する前に呼ぶ） */
    fun toNv21(image: Image): ByteArray {
        val w = image.width
        val h = image.height
        val out = ByteArray(w * h * 3 / 2)
        val yPlane = image.planes[0]
        val yBuf = yPlane.buffer
        for (row in 0 until h) {
            val base = row * yPlane.rowStride
            if (yPlane.pixelStride == 1) {
                yBuf.position(base)
                yBuf.get(out, row * w, w)
            } else {
                for (col in 0 until w) out[row * w + col] = yBuf.get(base + col * yPlane.pixelStride)
            }
        }
        val u = image.planes[1]
        val v = image.planes[2]
        val uBuf = u.buffer
        val vBuf = v.buffer
        var pos = w * h
        for (row in 0 until h / 2) {
            for (col in 0 until w / 2) {
                out[pos++] = vBuf.get(row * v.rowStride + col * v.pixelStride)
                out[pos++] = uBuf.get(row * u.rowStride + col * u.pixelStride)
            }
        }
        return out
    }

    fun nv21ToJpeg(nv21: ByteArray, width: Int, height: Int, quality: Int = 80): ByteArray {
        val bos = ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), quality, bos)
        return bos.toByteArray()
    }
}
