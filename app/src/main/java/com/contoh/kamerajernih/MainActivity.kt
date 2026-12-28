package com.contoh.kamerajernih

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    private lateinit var previewView: PreviewView
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private lateinit var recordButton: Button
    private val executor = Executors.newSingleThreadExecutor()

    private val REPLICATE_API_TOKEN = "r8_GlOcEH0Nrf2lYIdjSAloa2ITtrtWi0u29zMeI"

    private val requestPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            if (permissions.values.all { it }) {
                startVideoCamera()
            } else {
                Toast.makeText(this, "Izin kamera & mikrofon wajib diaktifkan", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootLayout = FrameLayout(this)

        previewView = PreviewView(this).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
        rootLayout.addView(previewView)

        recordButton = Button(this).apply {
            text = "MULAI REKAM VIDEO"
            textSize = 16f
            setBackgroundColor(0xFFE53935.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(48, 28, 48, 28)
        }
        val btnParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            bottomMargin = 80
        }
        rootLayout.addView(recordButton, btnParams)
        setContentView(rootLayout)

        recordButton.setOnClickListener {
            toggleVideoRecording()
        }

        val requiredPermissions = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (requiredPermissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            startVideoCamera()
        } else {
            requestPermissions.launch(requiredPermissions)
        }
    }

    private fun startVideoCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }

            val qualitySelector = QualitySelector.from(
                Quality.HIGHEST,
                FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
            )
            val recorder = Recorder.Builder()
                .setQualitySelector(qualitySelector)
                .build()
            videoCapture = VideoCapture.withOutput(recorder)

            val cameraSelector = CameraSelector.DEFAULT_FRONT_CAMERA

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(this, cameraSelector, preview, videoCapture)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun toggleVideoRecording() {
        val vc = videoCapture ?: return

        val currentRecording = activeRecording
        if (currentRecording != null) {
            currentRecording.stop()
            activeRecording = null
            recordButton.text = "MULAI REKAM VIDEO"
            recordButton.setBackgroundColor(0xFFE53935.toInt())
            return
        }

        val name = "VideoJernih_${System.currentTimeMillis()}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/KameraJernih")
            }
        }

        val outputOptions = MediaStoreOutputOptions.Builder(
            contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        recordButton.text = "STOP & JERNIHKAN AI"
        recordButton.setBackgroundColor(0xFF212121.toInt())

        activeRecording = vc.output
            .prepareRecording(this, outputOptions)
            .apply {
                if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    withAudioEnabled()
                }
            }
            .start(ContextCompat.getMainExecutor(this)) { event ->
                if (event is VideoRecordEvent.Finalize) {
                    if (!event.hasError()) {
                        val savedUri = event.outputResults.outputUri
                        Toast.makeText(this, "Video tersimpan! Memulai AI Upscale...", Toast.LENGTH_LONG).show()
                        processVideoWithHeavyAI(savedUri.toString())
                    } else {
                        Toast.makeText(this, "Gagal merekam: ${event.error}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
    }

    private fun processVideoWithHeavyAI(videoUriString: String) {
        executor.execute {
            try {
                val uri = android.net.Uri.parse(videoUriString)
                val inputStream = contentResolver.openInputStream(uri)
                val bytes = inputStream?.readBytes() ?: return@execute
                inputStream.close()

                val base64Video = "data:video/mp4;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)

                val client = OkHttpClient.Builder()
                    .connectTimeout(60, TimeUnit.SECONDS)
                    .readTimeout(120, TimeUnit.SECONDS)
                    .build()

                val jsonBody = JSONObject().apply {
                    put("version", "42fed1c4974146d4d2414e2be2c5277c7fcf05fcc3a73abf41610695738c1d7b")
                    put("input", JSONObject().apply {
                        put("video", base64Video)
                        put("scale", 2)
                        put("face_enhance", true)
                    })
                }

                val apiUrl = "https://api." + "https://replicate.com"
                val request = Request.Builder()
                    .url(apiUrl)
                    .addHeader("Authorization", "Token $REPLICATE_API_TOKEN")
                    .addHeader("Content-Type", "application/json")
                    .post(jsonBody.toString().toRequestBody("application/json".toMediaType()))
                    .build()

                val response = client.newCall(request).execute()
                val responseText = response.body?.string()

                runOnUiThread {
                    if (response.isSuccessful) {
                        Toast.makeText(this, "AI sedang merender wajah jernih! Cek hasil di dashboard Replicate.", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this, "Error AI Server: $responseText", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Gagal kirim ke AI: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }
}
