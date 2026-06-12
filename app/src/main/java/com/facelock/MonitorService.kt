package com.facelock

import android.app.*
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.*
import android.util.Log
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlin.coroutines.resume

class MonitorService : Service() {

    companion object {
        var isRunning = false
        private const val CHANNEL = "facelock"
        private const val NOTIF_ID = 42
        private const val INTERVAL_MS = 3000L
        private const val MISMATCH_LIMIT = 3
        private const val SIMILARITY_THRESHOLD = 0.75f
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val analyzer = FaceAnalyzer()
    private lateinit var dpm: DevicePolicyManager
    private lateinit var adminComp: ComponentName
    private var reference: FloatArray? = null
    private var mismatches = 0

    private val bgThread = HandlerThread("MonitorCam").also { it.start() }
    private val bgHandler = Handler(bgThread.looper)

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        adminComp = ComponentName(this, AdminReceiver::class.java)
        reference = FaceStore.load(this)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Face Lock", NotificationManager.IMPORTANCE_LOW))
        startForeground(NOTIF_ID, NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("Face Lock").setContentText("Monitoring active")
            .setSmallIcon(android.R.drawable.ic_menu_camera).build())
        startLoop()
    }

    override fun onDestroy() {
        isRunning = false; scope.cancel(); bgThread.quitSafely(); super.onDestroy()
    }

    override fun onBind(intent: Intent?) = null

    private fun startLoop() {
        scope.launch {
            while (isActive) {
                try {
                    val bmp = captureFrame()
                    if (bmp != null) processFrame(bmp)
                } catch (e: Exception) { Log.e("FaceLock", "Monitor error", e) }
                delay(INTERVAL_MS)
            }
        }
    }

    private suspend fun processFrame(bmp: Bitmap) {
        val ref = reference ?: return
        val vec = analyzer.getFaceVector(bmp) ?: run { mismatches = 0; return }
        val sim = analyzer.cosineSimilarity(ref, vec)
        Log.d("FaceLock", "similarity=$sim mismatches=$mismatches")
        if (sim < SIMILARITY_THRESHOLD) {
            if (++mismatches >= MISMATCH_LIMIT) { lockDevice(); mismatches = 0 }
        } else {
            mismatches = 0
        }
    }

    private fun lockDevice() {
        if (dpm.isAdminActive(adminComp)) { dpm.lockNow(); Log.d("FaceLock", "Locked — wrong face") }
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
}
