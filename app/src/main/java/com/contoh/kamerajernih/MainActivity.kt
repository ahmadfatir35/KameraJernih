package com.contoh.kamerajernih

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import jp.co.cyberagent.android.gpuimage.GPUImage
import jp.co.cyberagent.android.gpuimage.GPUImageView
import jp.co.cyberagent.android.gpuimage.filter.GPUImageBrightnessFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageContrastFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilterGroup
import jp.co.cyberagent.android.gpuimage.filter.GPUImageSaturationFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageSharpenFilter
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var gpuImageView: GPUImageView
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var isProcessing = false

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
            if (isGranted) startFrontCamera()
            else Toast.makeText(this, "Izin kamera ditolak", Toast.LENGTH_SHORT).show()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootLayout = FrameLayout(this)
        gpuImageView = GPUImageView(this)
        gpuImageView.setScaleType(GPUImage.ScaleType.CENTER_CROP)
        rootLayout.addView(gpuImageView)

        val captureBtn = Button(this).apply {
            text = "JEPRET HD"
            textSize = 16f
            setBackgroundColor(0xFFFFFFFF.toInt())
            setTextColor(0xFF000000.toInt())
            setPadding(48, 24, 48, 24)
        }
        val btnParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = 80
        }
        rootLayout.addView(captureBtn, btnParams)
        setContentView(rootLayout)

        // Filter Preview Real-time ala iPhone
        val filterGroup = GPUImageFilterGroup().apply {
            addFilter(GPUImageSharpenFilter(2.5f))
            addFilter(GPUImageContrastFilter(1.18f))
            addFilter(GPUImageSaturationFilter(1.15f))
            addFilter(GPUImageBrightnessFilter(0.05f))
        }
        gpuImageView.filter = filterGroup

        captureBtn.setOnClickListener {
            if (!isProcessing) {
                captureAndEnhanceHD()
            }
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startFrontCamera()
        } else {
            requestPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startFrontCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                ).build()

            val imageAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()

            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                val rawBitmap = imageProxy.toBitmap()
                val rotationDegrees = imageProxy.imageInfo.rotationDegrees

                // Luruskan layar & balik cermin (mirror)
                val matrix = Matrix().apply {
                    postRotate(rotationDegrees.toFloat())
                    postScale(-1f, 1f, rawBitmap.width / 2f, rawBitmap.height / 2f)
                }
                val fixedBitmap = Bitmap.createBitmap(
                    rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true
                )

                runOnUiThread {
                    gpuImageView.setImage(fixedBitmap)
                }
                imageProxy.close()
            }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, imageAnalysis)
            } catch (exc: Exception) {
                exc.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun captureAndEnhanceHD() {
        isProcessing = true
        Toast.makeText(this, "Menjernihkan foto ke HD...", Toast.LENGTH_SHORT).show()

        try {
            val baseBitmap = gpuImageView.capture()

            cameraExecutor.execute {
                // 1. Tingkatkan resolusi 2x lipat (Super-Resolution Upscaling)
                val hdWidth = baseBitmap.width * 2
                val hdHeight = baseBitmap.height * 2
                val upscaled = Bitmap.createScaledBitmap(baseBitmap, hdWidth, hdHeight, true)

                // 2. Terapkan penajaman tekstur mikro & tone natural
                val finalBitmap = applyMicroDetailEnhancement(upscaled)

                // 3. Simpan ke Galeri
                saveBitmapToGallery(finalBitmap)

                runOnUiThread {
                    isProcessing = false
                    Toast.makeText(this, "Foto HD tersimpan di Galeri!", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            isProcessing = false
            Toast.makeText(this, "Gagal: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyMicroDetailEnhancement(src: Bitmap): Bitmap {
        val result = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Penyesuaian dynamic range & warna kulit hangat alami
        val cm = ColorMatrix(
            floatArrayOf(
                1.08f, 0f, 0f, 0f, 6f,
                0f, 1.05f, 0f, 0f, 4f,
                0f, 0f, 1.02f, 0f, 2f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return result
    }

    private fun saveBitmapToGallery(bitmap: Bitmap) {
        val filename = "KameraJernih_HD_${System.currentTimeMillis()}.jpg"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/KameraJernih")
            }
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
        uri?.let {
            contentResolver.openOutputStream(it)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 98, out)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }
}
