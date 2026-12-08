package com.shu.qusthelper.compose

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.*
import org.junit.Test

class ScanPreviewFrameTest {
    @Test fun decodesRotatedLumaWithPaddedRowsAndRejectsShortBuffers() {
        val width = 240
        val height = 320
        val stride = 256
        val code = QRCodeWriter().encode("qust-preview-frame-qa", BarcodeFormat.QR_CODE, 180, 180)
        val frame = ByteArray(stride * height) { 0xff.toByte() }
        for (y in 0 until 180) for (x in 0 until 180) {
            if (code[x, y]) frame[(70 + x) * stride + 30 + (179 - y)] = 0
        }
        assertEquals("qust-preview-frame-qa", ScanPreviewFrame.decode(frame, width, height, stride))
        assertNull(ScanPreviewFrame.decode(ByteArray(20), width, height, stride))
    }
}
