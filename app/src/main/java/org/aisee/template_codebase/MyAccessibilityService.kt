package org.aisee.template_codebase

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.aisee.template_codebase.bookmark.BookmarkController
import org.aisee.template_codebase.camera.CameraCore
import org.aisee.template_codebase.camera.PhotoHandler
import org.aisee.template_codebase.tts.AiseeTtsService
import java.io.ByteArrayOutputStream

@SuppressLint("AccessibilityPolicy")
class MyAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    
    private var cameraCore: CameraCore? = null
    private var photoHandler: PhotoHandler? = null
    private var ttsService: AiseeTtsService? = null
    private var bookmarkController: BookmarkController? = null
    
    // Tracks which bookmark index to read next with DPAD_UP
    private var dpadUpIndex = 1

    override fun onServiceConnected() {
        Log.d(TAG, "Accessibility Service Connected")
        initializeComponents()
    }

    private fun initializeComponents() {
        try {
            // Initialize TTS service (using AIsee API)
            ttsService = AiseeTtsService(this)
            
            // Initialize Camera components
            cameraCore = CameraCore(this)
            photoHandler = PhotoHandler(this)
            
            // Bind photo capture to camera
            val imageCapture = photoHandler?.getImageCapture()
            if (imageCapture != null) {
                cameraCore?.bind(listOf(imageCapture))
                Log.d(TAG, "Camera bound successfully")
            }
            
            // Initialize BookmarkController
            bookmarkController = BookmarkController(this, ttsService!!)
            
            Log.d(TAG, "All components initialized successfully")
            scope.launch {
                ttsService?.speakNow("Bookmark service ready")
            }
            
        } catch (e: Exception) {
            Log.e(TAG, "Error initializing components", e)
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            val keyCodeName = KeyEvent.keyCodeToString(event.keyCode)
            Log.d(TAG, "Physical Button Pressed: $keyCodeName")

            when (event.keyCode) {
                KeyEvent.KEYCODE_F2 -> {
                    // Capture photo from camera and create bookmark
                    capturePhoto()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    // Read first bookmark (index 0)
                    readBookmarkAtIndex(0)
                    // Reset DPAD_UP index
                    dpadUpIndex = 1
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    // Read next bookmark (starting at index 1, incrementing each time)
                    readBookmarkAtIndex(dpadUpIndex)
                    dpadUpIndex++
                    return true
                }
            }
        }
        return false
    }

    private fun capturePhoto() {
        Log.d(TAG, "Capturing photo from camera...")
        
        scope.launch {
            ttsService?.speakNow("Taking photo")
        }
        
        photoHandler?.takePhoto(object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                try {
                    // Convert ImageProxy to Bitmap
                    val bitmap = imageProxyToBitmap(image)
                    
                    if (bitmap != null) {
                        Log.d(TAG, "Photo captured: ${bitmap.width}x${bitmap.height}")
                        bookmarkController?.processScreenshot(bitmap)
                    } else {
                        Log.e(TAG, "Failed to convert image to bitmap")
                        scope.launch {
                            ttsService?.speakNow("Failed to capture photo")
                        }
                    }
                } finally {
                    image.close()
                }
            }

            override fun onError(exception: ImageCaptureException) {
                Log.e(TAG, "Photo capture failed", exception)
                scope.launch {
                    ttsService?.speakNow("Photo capture failed")
                }
            }
        })
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        return try {
            val format = image.format
            Log.d(TAG, "Image format: $format, planes: ${image.planes.size}")
            
            when (format) {
                ImageFormat.JPEG -> {
                    // JPEG format - direct decode
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
                ImageFormat.YUV_420_888 -> {
                    // YUV format - convert to JPEG first
                    yuvToJpegBitmap(image)
                }
                else -> {
                    // Try direct decode as fallback
                    val buffer = image.planes[0].buffer
                    val bytes = ByteArray(buffer.remaining())
                    buffer.get(bytes)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error converting ImageProxy to Bitmap", e)
            null
        }
    }

    private fun yuvToJpegBitmap(image: ImageProxy): Bitmap? {
        val yBuffer = image.planes[0].buffer
        val uBuffer = image.planes[1].buffer
        val vBuffer = image.planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)

        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
        val out = ByteArrayOutputStream()
        yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), 90, out)
        val imageBytes = out.toByteArray()
        
        return BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
    }

    private fun readBookmarkAtIndex(index: Int) {
        Log.d(TAG, "Reading bookmark at index $index")
        bookmarkController?.readBookmark(index)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Use this to intercept UI events if needed
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Log.d(TAG, "Accessibility Service Unbound")
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {
        Log.d(TAG, "Accessibility Service Interrupted")
    }

    private fun cleanup() {
        ttsService?.shutdown()
        cameraCore?.onDestroy()
        
        ttsService = null
        bookmarkController = null
        photoHandler = null
        cameraCore = null
    }

    companion object {
        private const val TAG = "MyAccessibilityService"
    }
}
