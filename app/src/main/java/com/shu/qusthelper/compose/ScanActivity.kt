package com.shu.qusthelper.compose

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.ImageFormat
import android.hardware.Camera
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.zxing.*

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

@Suppress("DEPRECATION") // One-shot preview keeps frame ownership with the platform.
class ScanActivity : ComponentActivity(), SurfaceHolder.Callback {
    private lateinit var preview: SurfaceView
    private lateinit var status: TextView
    private lateinit var output: TextView
    private lateinit var torch: Button
    private lateinit var zoom: SeekBar
    private lateinit var copy: Button
    private lateinit var open: Button
    private var camera: Camera? = null
    private var scanning = false
    private var resumed = false
    private var picking = false
    private var torchOn = false
    private var result: String? = null
    private var lastFrame = 0L

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else status.text = "相机权限未开启，仍可从相册识别"
    }
    private val photo = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) { picking = false; startCamera() }
        else lifecycleScope.launch {
            status.text = "正在识别图片…"
            val text = withContext(Dispatchers.IO) { runCatching { decodePhoto(uri) }.getOrNull() }
            picking = false
            if (text == null) status.text = "没有识别到条码，或图片无法读取" else showResult(text)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun row() = LinearLayout(this).also { layout.addView(it) }
        fun button(parent: LinearLayout, label: String, action: () -> Unit) = Button(this).apply {
            text = label
            setOnClickListener { action() }
            parent.addView(this, LinearLayout.LayoutParams(0, -2, 1f))
        }
        val top = row()
        button(top, "返回") { finish() }
        button(top, "从相册识别") { picking = true; releaseCamera(); photo.launch("image/*") }
        status = TextView(this).apply { text = "通用扫一扫 · 不自动打开链接" }
        layout.addView(status)
        preview = SurfaceView(this).apply { holder.addCallback(this@ScanActivity) }
        layout.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        val controls = row()
        button(controls, "开始相机扫码") {
            result = null; output.text = ""; copy.isEnabled = false; open.isEnabled = false
            if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
            else permission.launch(Manifest.permission.CAMERA)
        }
        torch = button(controls, "手电筒") { toggleTorch() }.apply { isEnabled = false }
        layout.addView(TextView(this).apply { text = "相机变焦（硬件支持时可用）" })
        zoom = SeekBar(this).apply {
            contentDescription = "相机变焦"; isEnabled = false
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) updateCamera { it.zoom = value }
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        layout.addView(zoom)
        output = TextView(this).apply { setTextIsSelectable(true); maxLines = 5 }
        layout.addView(output)
        val actions = row()
        copy = button(actions, "复制完整内容") {
            result?.let { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("扫码内容", it)) }
        }.apply { isEnabled = false }
        open = button(actions, "打开网页…") {
            result?.let(ScanResultPolicy::webUrl)?.let { url ->
                android.app.AlertDialog.Builder(this).setTitle("确认打开外部网页")
                    .setMessage("${URIHost(url)}\n\n仅在确认信任来源时继续。")
                    .setNegativeButton("取消", null).setPositiveButton("打开") { _, _ ->
                        if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)) }.isFailure)
                            status.text = "未找到可打开网页的应用"
                    }.show()
            }
        }.apply { isEnabled = false }
        setContentView(layout)
        savedInstanceState?.getString("scan_result")?.let(::showResult)
    }

    private fun URIHost(url: String) = Uri.parse(url).host.orEmpty()
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("scan_result", result) }
    override fun onResume() { super.onResume(); resumed = true; startCamera() }
    override fun onPause() { resumed = false; releaseCamera(); super.onPause() }
    override fun surfaceCreated(holder: SurfaceHolder) { startCamera() }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
    override fun surfaceDestroyed(holder: SurfaceHolder) { releaseCamera() }

    private fun startCamera() {
        if (!resumed || picking || result != null || camera != null || !preview.holder.surface.isValid ||
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        try {
            val info = Camera.CameraInfo()
            val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
                Camera.getCameraInfo(it, info); info.facing == Camera.CameraInfo.CAMERA_FACING_BACK
            } ?: throw IllegalStateException("No rear camera")
            val current = Camera.open(id).also { camera = it }
            val degrees = when (preview.display.rotation) { Surface.ROTATION_90 -> 90; Surface.ROTATION_180 -> 180; Surface.ROTATION_270 -> 270; else -> 0 }
            current.setDisplayOrientation((info.orientation - degrees + 360) % 360)
            val params = current.parameters
            if (params.supportedFocusModes?.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE) == true) {
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            }
            if (params.supportedPreviewFormats?.contains(ImageFormat.NV21) == true) params.previewFormat = ImageFormat.NV21
            params.supportedPreviewSizes.orEmpty()
                .filter { it.width >= 640 && it.height >= 480 && it.width <= 1600 }
                .minByOrNull { kotlin.math.abs(it.width * 3 - it.height * 4) * 10 + kotlin.math.abs(it.width - 1280) }
                ?.let { params.setPreviewSize(it.width, it.height) }
            current.parameters = params
            zoom.max = if (params.isZoomSupported) params.maxZoom else 0
            zoom.progress = 0
            zoom.isEnabled = zoom.max > 0
            torch.isEnabled = params.supportedFlashModes?.contains(Camera.Parameters.FLASH_MODE_TORCH) == true
            current.setPreviewDisplay(preview.holder)
            current.startPreview()
            status.text = "对准二维码或条形码 · 不自动打开链接"
            scanning = true
            requestFrame(current)
        } catch (_: Exception) {
            releaseCamera()
            status.text = "后置相机不可用，仍可从相册识别"
        }
    }

    private fun requestFrame(current: Camera) {
        if (!scanning || camera !== current) return
        current.setOneShotPreviewCallback { bytes, _ ->
            if (camera !== current) return@setOneShotPreviewCallback
            if (bytes == null) { requestFrame(current); return@setOneShotPreviewCallback }
            if (SystemClock.elapsedRealtime() - lastFrame < 200) { requestFrame(current); return@setOneShotPreviewCallback }
            lastFrame = SystemClock.elapsedRealtime()
            val params = current.parameters
            val size = params.previewSize
            val stride = if (params.previewFormat == ImageFormat.YV12) (size.width + 15) and -16 else size.width
            lifecycleScope.launch {
                val text = withContext(Dispatchers.Default) {
                    ScanPreviewFrame.decode(bytes, size.width, size.height, stride)
                }
                if (camera === current) {
                    if (text == null) requestFrame(current) else showResult(text)
                }
            }
        }
    }

    private fun releaseCamera() {
        scanning = false
        val current = camera
        camera = null
        if (current != null) {
            runCatching { current.setOneShotPreviewCallback(null); current.stopPreview() }
            runCatching { current.release() }
        }
        torchOn = false
        torch.text = "手电筒"; torch.isEnabled = false; zoom.isEnabled = false
    }

    private fun updateCamera(change: (Camera.Parameters) -> Unit): Boolean {
        val current = camera ?: return false
        return runCatching { current.parameters = current.parameters.apply(change) }.isSuccess
    }

    private fun toggleTorch() {
        if (updateCamera { it.flashMode = if (torchOn) Camera.Parameters.FLASH_MODE_OFF else Camera.Parameters.FLASH_MODE_TORCH }) {
            torchOn = !torchOn
            torch.text = if (torchOn) "关闭手电" else "手电筒"
        } else status.text = "相机未能切换手电筒"
    }

    private fun showResult(text: String) {
        releaseCamera()
        result = text
        status.text = "识别成功 · 请核对内容"
        output.text = text.take(500)
        copy.isEnabled = true
        open.isEnabled = ScanResultPolicy.webUrl(text) != null
    }

    private fun decodePhoto(uri: Uri): String? {
        val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val factor = max(1, (max(info.size.width, info.size.height) + 1799) / 1800)
                decoder.setTargetSampleSize(factor)
            }
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            opts.inSampleSize = Integer.highestOneBit(max(1, max(opts.outWidth, opts.outHeight) / 900))
            opts.inJustDecodeBounds = false
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
        }
        try {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            val picture = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
            return ScanPreviewFrame.read(picture) ?: ScanPreviewFrame.read(picture.invert())
        } finally { bitmap.recycle() }
    }
}
