package com.shu.qusthelper.compose

import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer

internal object ScanPreviewFrame {
    fun decode(bytes: ByteArray, width: Int, height: Int, stride: Int): String? {
        if (width <= 0 || height <= 0 || stride < width || stride.toLong() * height > bytes.size) return null
        fun region(x: Int, y: Int, w: Int, h: Int): String? {
            val source = PlanarYUVLuminanceSource(bytes, stride, height, x, y, w, h, false)
            return read(source) ?: read(source.invert())
        }
        region(0, 0, width, height)?.let { return it }
        if (width < 320 || height < 240) return null
        // Multiple codes in one preview can confuse a full-frame detector. Try overlapping regions.
        val w = width * 2 / 3
        val h = height * 2 / 3
        for ((x, y) in listOf(
            (width - w) / 2 to (height - h) / 2, 0 to 0,
            width - w to 0, 0 to height - h, width - w to height - h
        )) region(x, y, w, h)?.let { return it }
        return null
    }

    fun read(source: LuminanceSource): String? = try {
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (_: ReaderException) { null }
}
