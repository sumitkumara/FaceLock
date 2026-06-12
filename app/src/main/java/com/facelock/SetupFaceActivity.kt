package com.facelock

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.*
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.facelock.databinding.ActivitySetupFaceBinding
import kotlinx.coroutines.*
import kotlin.coroutines.resume

class SetupFaceActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetupFaceBinding
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val analyzer = FaceAnalyzer()
    private val samples = mutableListOf<FloatArray>()
    private val TARGET = 5

    private val bgThread = HandlerThread("SetupCam").also { it.start() }
    private val bgHandler = Handler(bgThread.looper)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySetupFaceBinding.inflate(layoutInflater)
        setContentView(binding.root)
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 1)
        }
        binding.tvInstructions.text = "Look straight at the camera\nTap Capture (0/$TARGET)"
        binding.btnCapture.setOnClickListener { captureSample() }
    }

    private fun captureSample() {
        binding.btnCapture.isEnabled = false
        binding.tvInstructions.text = "Hold still..."
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { captureFrame() }
            if (bmp == null) {
                Toast.makeText(this@SetupFaceActivity, "Camera error, try again", Toast.LENGTH_SHORT).show()
                binding.btnCapture.isEnabled = true; return@launch
            }
            val vec = analyzer.getFaceVector(bmp)
            if (vec == null) {
                Toast.makeText(this@SetupFaceActivity, "No face detected, try again", Toast.LENGTH_SHORT).show()
                binding.btnCapture.isEnabled = true; return@launch
            }
            samples.add(vec)
            if (samples.size < TARGET) {
                binding.tvInstructions.text = "Good! Tilt your head slightly\nTap Capture (${samples.size}/$TARGET)"
                binding.btnCapture.isEnabled = true
            } else {
                val avg = FloatArray(vec.size) { i ->
                    samples.sumOf { it[i].toDouble() }.toFloat() / samples.size
                }
                FaceStore.save(this@SetupFaceActivity, avg)
                Toast.makeText(this@SetupFaceActivity, "Face registered!", Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }

    private suspend fun captureFrame(): Bitmap? = suspendCancellableCoroutine { cont ->
        val mgr = getSystemService(CAMERA_SERVICE) as CameraManager
        val frontId = mgr.cameraIdList.firstOrNull {
            mgr.getCameraCharacteristics(it)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
        } ?: run { cont.resume(null); return@suspendCancellableCoroutine }
        val reader = ImageReader.newInstance(640, 480, android.graphics.ImageFormat.JPEG, 1)
        try {
            mgr.openCamera(frontId, object : CameraDevice.StateCallback() {
                override fun onOpened(cam: CameraDevice) {
                    reader.setOnImageAvailableListener({ r ->
                        val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                        val buf = img.planes[0].buffer
                        val bytes = ByteArray(buf.remaining()).also { buf.get(it) }
                        img.close(); cam.close()
                        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        val flipped = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height,
                            Matrix().apply { preScale(-1f, 1f) }, false)
                        cont.resume(flipped)
                    }, bgHandler)
                    cam.createCaptureSession(listOf(reader.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            s.capture(cam.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)
                                .apply { addTarget(reader.surface) }.build(), null, bgHandler)
                        }
                        override fun onConfigureFailed(s: CameraCaptureSession) {
                            cam.close(); if (cont.isActive) cont.resume(null)
                        }
                    }, bgHandler)
                }
                override fun onDisconnected(cam: CameraDevice) { cam.close(); if (cont.isActive) cont.resume(null) }
                override fun onError(cam: CameraDevice, e: Int) { cam.close(); if (cont.isActive) cont.resume(null) }
            }, bgHandler)
        } catch (e: Exception) { if (cont.isActive) cont.resume(null) }
    }

    override fun onDestroy() { scope.cancel(); bgThread.quitSafely(); super.onDestroy() }
}
