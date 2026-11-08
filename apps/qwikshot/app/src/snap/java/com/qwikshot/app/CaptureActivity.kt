package com.qwikshot.app

import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.AudioManager
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.OrientationEventListener
import android.view.Surface
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.qwikshot.app.databinding.ActivityCaptureBinding
import java.io.File
import java.io.IOException
import java.util.concurrent.ExecutionException
import kotlin.concurrent.thread

/**
 * QwiKSnap's one-tap camera. The bubble opens this screen; it then runs on its own:
 *
 * ```
 * camera opens ─▶ preview streaming ─▶ settle 300 ms ─▶ focus + expose on the centre
 *   ─▶ (focus locked, or 1.5 s) ─▶ shutter: flash, sound, haptic ─▶ saved to DCIM/QwiKSnap
 *   ─▶ thumbnail for 1.2 s (tap it to open the photo) ─▶ closes, back to the previous app
 * ```
 *
 * Android does not let one app press another app's shutter button, so QwiKSnap
 * has its own capture screen instead of driving the phone's camera app. It uses
 * the back camera through CameraX and saves straight to the gallery. The bubble
 * hides while this screen shows ([QwiKShotAccessibilityService.setCaptureScreenShowing]).
 *
 * It can show over the lock screen, like the phone's own camera. While locked,
 * the thumbnail does not open the gallery, so nothing else on the phone is reachable.
 */
class CaptureActivity : AppCompatActivity() {

    private enum class Stage { WAITING_FOR_PERMISSION, STARTING, FOCUSING, SHOOTING, DONE }

    private lateinit var binding: ActivityCaptureBinding
    private lateinit var prefs: QwiKShotPrefs
    private lateinit var orientationListener: OrientationEventListener
    private val mainHandler = Handler(Looper.getMainLooper())
    private val shutterSound = MediaActionSound()

    private var stage = Stage.STARTING
    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    /** Photo rotation from how the phone is held, so a sideways photo comes out sideways. */
    private var targetRotation = Surface.ROTATION_0

    private val startTimeout = Runnable {
        if (stage == Stage.STARTING || stage == Stage.FOCUSING) fail(R.string.capture_start_failed)
    }
    private val focusRunnable = Runnable { focusThenShoot() }
    private val shootRunnable = Runnable { shoot() }
    private val closeRunnable = Runnable { close() }

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (SnapPhotos.hasPermissions(this)) {
                startCamera()
            } else {
                fail(R.string.capture_permission_denied)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        binding = ActivityCaptureBinding.inflate(layoutInflater)
        setContentView(binding.root)
        prefs = QwiKShotPrefs(this)

        hideSystemBars()
        applyInsets()
        shutterSound.load(MediaActionSound.SHUTTER_CLICK)
        orientationListener = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                targetRotation = when (orientation) {
                    in 45 until 135 -> Surface.ROTATION_270
                    in 135 until 225 -> Surface.ROTATION_180
                    in 225 until 315 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                imageCapture?.targetRotation = targetRotation
            }
        }

        binding.cancelButton.setOnClickListener { close() }
        binding.thumbnail.setOnClickListener { openSavedPhoto() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = close()
        })

        binding.statusText.setText(R.string.capture_focusing)
        val missing = SnapPhotos.missingPermissions(this)
        if (missing.isEmpty()) {
            startCamera()
        } else {
            stage = Stage.WAITING_FOR_PERMISSION
            binding.statusText.isVisible = false
            permissionRequest.launch(missing)
        }
    }

    override fun onStart() {
        super.onStart()
        QwiKShotAccessibilityService.setCaptureScreenShowing(true)
        if (orientationListener.canDetectOrientation()) orientationListener.enable()
    }

    override fun onStop() {
        orientationListener.disable()
        QwiKShotAccessibilityService.setCaptureScreenShowing(false)
        super.onStop()
        // Home, Recents, a call coming in, or the photo opening in the gallery:
        // this screen is single-use, so it does not wait in the background. The
        // permission dialog does not stop it, so a first-run request survives.
        if (!isChangingConfigurations && stage != Stage.WAITING_FOR_PERMISSION) close()
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        shutterSound.release()
        super.onDestroy()
    }

    // ---------------------------------------------------------------------------------------------
    // Layout
    // ---------------------------------------------------------------------------------------------

    /** Full-screen camera; a swipe from the edge brings the bars back for a moment. */
    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    /** Keeps the cancel button, thumbnail and status clear of bars and the camera cutout. */
    private fun applyInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.controls) { view, insets ->
            val bars = insets.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.updatePadding(
                left = maxOf(bars.left, cutout.left),
                top = maxOf(bars.top, cutout.top),
                right = maxOf(bars.right, cutout.right),
                bottom = maxOf(bars.bottom, cutout.bottom),
            )
            insets
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Camera
    // ---------------------------------------------------------------------------------------------

    private fun startCamera() {
        stage = Stage.STARTING
        binding.statusText.isVisible = true
        mainHandler.postDelayed(startTimeout, START_TIMEOUT_MS)
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (isFinishing || isDestroyed) return@addListener
            val provider = try {
                providerFuture.get()
            } catch (e: ExecutionException) {
                Log.w(TAG, "Camera provider unavailable", e)
                fail(R.string.capture_start_failed)
                return@addListener
            } catch (e: InterruptedException) {
                fail(R.string.capture_start_failed)
                return@addListener
            }
            bindCamera(provider)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindCamera(provider: ProcessCameraProvider) {
        val selector = chooseCamera(provider) ?: run {
            fail(R.string.capture_no_camera)
            return
        }
        binding.previewView.display?.rotation?.let { targetRotation = it }

        val preview = Preview.Builder().build()
        preview.surfaceProvider = binding.previewView.surfaceProvider
        val capture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setFlashMode(if (prefs.snapFlashAuto) ImageCapture.FLASH_MODE_AUTO else ImageCapture.FLASH_MODE_OFF)
            .setTargetRotation(targetRotation)
            .build()

        val bound = try {
            provider.unbindAll()
            provider.bindToLifecycle(this, selector, preview, capture)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Could not bind the camera", e)
            fail(R.string.capture_start_failed)
            return
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Could not bind the camera", e)
            fail(R.string.capture_start_failed)
            return
        }
        camera = bound
        imageCapture = capture

        bound.cameraInfo.cameraState.observe(this) { state -> onCameraState(state) }
        binding.previewView.previewStreamState.observe(this) { streamState ->
            if (streamState == PreviewView.StreamState.STREAMING && stage == Stage.STARTING) {
                stage = Stage.FOCUSING
                // A few frames for auto-exposure to settle after the camera opens.
                mainHandler.postDelayed(focusRunnable, SETTLE_MS)
            }
        }
    }

    /** The back camera, or the front one on the rare tablet that has no back camera. */
    private fun chooseCamera(provider: ProcessCameraProvider): CameraSelector? =
        listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA).firstOrNull { selector ->
            try {
                provider.hasCamera(selector)
            } catch (e: Exception) {
                // CameraInfoUnavailableException: treat as "not this one".
                false
            }
        }

    private fun onCameraState(state: CameraState) {
        val error = state.error ?: return
        if (stage == Stage.DONE || stage == Stage.SHOOTING) return
        Log.w(TAG, "Camera error ${error.code}", error.cause)
        when (error.code) {
            CameraState.ERROR_CAMERA_IN_USE,
            CameraState.ERROR_MAX_CAMERAS_IN_USE -> fail(R.string.capture_camera_busy)
            CameraState.ERROR_CAMERA_DISABLED -> fail(R.string.capture_camera_disabled)
            else -> if (error.type == CameraState.ErrorType.CRITICAL) fail(R.string.capture_start_failed)
        }
    }

    /** Focus and expose on the middle of the frame, then shoot when locked or after 1.5 s. */
    private fun focusThenShoot() {
        if (stage != Stage.FOCUSING) return
        val cam = camera ?: return shoot()
        val view = binding.previewView
        val point = view.meteringPointFactory.createPoint(view.width / 2f, view.height / 2f)
        val action = FocusMeteringAction.Builder(
            point,
            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE,
        ).disableAutoCancel().build()
        if (!cam.cameraInfo.isFocusMeteringSupported(action)) {
            // Fixed-focus camera: nothing to wait for.
            shoot()
            return
        }
        showFocusRing()
        val result = cam.cameraControl.startFocusAndMetering(action)
        // Locked or not, take the picture; a failed lock still beats a missed shot.
        result.addListener({ shoot() }, ContextCompat.getMainExecutor(this))
        mainHandler.postDelayed(shootRunnable, FOCUS_TIMEOUT_MS)
    }

    private fun shoot() {
        if (stage != Stage.FOCUSING) return
        stage = Stage.SHOOTING
        mainHandler.removeCallbacks(shootRunnable)
        mainHandler.removeCallbacks(startTimeout)
        val capture = imageCapture ?: return fail(R.string.capture_failed)
        capture.targetRotation = targetRotation

        val takenAt = System.currentTimeMillis()
        val output = outputOptions(takenAt) ?: return fail(R.string.capture_failed)
        shutterFed = false
        capture.takePicture(
            output,
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                // The moment the sensor starts the exposure: flash and sound now,
                // so they line up with the real shot rather than the request.
                override fun onCaptureStarted() = shutterFeedback()

                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    shutterFeedback()
                    onSaved(outputFileResults.savedUri, takenAt)
                }

                override fun onError(exception: ImageCaptureException) {
                    Log.w(TAG, "Capture failed (${exception.imageCaptureError})", exception)
                    fail(R.string.capture_failed)
                }
            },
        )
    }

    /**
     * A new gallery entry in DCIM/QwiKSnap named like `11.08_Photo_181530.jpg`.
     * Android 10+ places it by RELATIVE_PATH and renames on a clash. Android 9
     * needs the full file path, so pick a free name there ourselves.
     */
    private fun outputOptions(takenAt: Long): ImageCapture.OutputFileOptions? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, SnapPhotos.fileName(takenAt))
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/${SnapPhotos.ALBUM}")
        } else {
            val file = legacyPhotoFile(takenAt) ?: return null
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            @Suppress("DEPRECATION")
            values.put(MediaStore.MediaColumns.DATA, file.absolutePath)
        }
        return ImageCapture.OutputFileOptions.Builder(
            contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            values,
        ).build()
    }

    /** Android 9 only: DCIM/QwiKSnap/<name>.jpg, with _2, _3… if that second is taken. */
    private fun legacyPhotoFile(takenAt: Long): File? {
        @Suppress("DEPRECATION")
        val album = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), SnapPhotos.ALBUM)
        if (!album.isDirectory && !album.mkdirs()) {
            Log.w(TAG, "Could not create $album")
            return null
        }
        val base = SnapPhotos.baseName(takenAt)
        return generateSequence(1) { it + 1 }
            .map { n -> File(album, if (n == 1) "$base.jpg" else "${base}_$n.jpg") }
            .first { !it.exists() }
    }

    // ---------------------------------------------------------------------------------------------
    // After the shot
    // ---------------------------------------------------------------------------------------------

    private var savedUri: Uri? = null

    private fun onSaved(uri: Uri?, takenAt: Long) {
        if (isFinishing || isDestroyed) return
        stage = Stage.DONE
        savedUri = uri
        hapticConfirm()
        binding.statusText.text = getString(R.string.capture_saved, savedName(uri) ?: SnapPhotos.fileName(takenAt))
        binding.focusRing.animate().alpha(0f).setDuration(FADE_MS).start()

        if (uri == null) {
            mainHandler.postDelayed(closeRunnable, REVIEW_MS)
            return
        }
        // Decode a small copy off the main thread; the full photo is several MB.
        val resolver = contentResolver
        thread(name = "qwiksnap-thumbnail") {
            val bitmap = loadThumbnail(resolver, uri)
            mainHandler.post { showThumbnail(bitmap) }
        }
    }

    /** The name the gallery actually used (Android 10+ adds " (1)" on a clash). */
    private fun savedName(uri: Uri?): String? {
        uri ?: return null
        return try {
            contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun showThumbnail(bitmap: Bitmap?) {
        if (isFinishing || isDestroyed) return
        if (bitmap != null) {
            binding.thumbnail.setImageBitmap(bitmap)
            binding.thumbnail.isClickable = !isPhoneLocked()
            binding.thumbnail.isVisible = true
            binding.thumbnail.scaleX = THUMB_START_SCALE
            binding.thumbnail.scaleY = THUMB_START_SCALE
            binding.thumbnail.alpha = 0f
            binding.thumbnail.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(FADE_MS).start()
        }
        mainHandler.postDelayed(closeRunnable, REVIEW_MS)
    }

    /** Shows the photo in the phone's gallery app. Not while locked. */
    private fun openSavedPhoto() {
        val uri = savedUri ?: return
        if (isPhoneLocked()) return
        mainHandler.removeCallbacks(closeRunnable)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "image/jpeg")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startActivity(view)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No gallery app to show $uri", e)
        }
        close()
    }

    private fun isPhoneLocked(): Boolean =
        getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    // ---------------------------------------------------------------------------------------------
    // Feedback
    // ---------------------------------------------------------------------------------------------

    private fun showFocusRing() {
        val ring = binding.focusRing
        ring.scaleX = FOCUS_START_SCALE
        ring.scaleY = FOCUS_START_SCALE
        ring.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(FADE_MS).start()
    }

    /** Once per shot; a fallback call after the save is a no-op if the start already played it. */
    private var shutterFed = false

    /** White flash on screen, the shutter sound when the phone is not on silent, and a tick. */
    private fun shutterFeedback() {
        if (shutterFed || isFinishing) return
        shutterFed = true
        binding.flashOverlay.alpha = FLASH_ALPHA
        binding.flashOverlay.animate().alpha(0f).setDuration(FLASH_MS).start()
        binding.root.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)

        val audio = getSystemService(AudioManager::class.java)
        val ringerOn = audio?.ringerMode == AudioManager.RINGER_MODE_NORMAL
        // Some countries require the sound even on silent; the system says which.
        val mustPlay = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && MediaActionSound.mustPlayShutterSound()
        if (ringerOn || mustPlay) shutterSound.play(MediaActionSound.SHUTTER_CLICK)
    }

    private fun hapticConfirm() {
        val constant = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        binding.root.performHapticFeedback(constant)
    }

    private fun fail(@StringRes message: Int) {
        if (stage == Stage.DONE && isFinishing) return
        stage = Stage.DONE
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        close()
    }

    /** Leaves no trace in Recents and returns to whatever was on screen before. */
    private fun close() {
        if (isFinishing) return
        stage = Stage.DONE
        mainHandler.removeCallbacksAndMessages(null)
        binding.root.visibility = View.INVISIBLE
        finishAndRemoveTask()
    }

    private companion object {
        const val TAG = "QwiKSnap"

        const val START_TIMEOUT_MS = 8_000L
        const val SETTLE_MS = 300L
        const val FOCUS_TIMEOUT_MS = 1_500L
        const val REVIEW_MS = 1_200L

        const val FADE_MS = 160L
        const val FLASH_MS = 220L
        const val FLASH_ALPHA = 0.85f
        const val FOCUS_START_SCALE = 1.35f
        const val THUMB_START_SCALE = 0.7f

        const val THUMB_TARGET_PX = 360

        /** A small, correctly rotated copy of the photo for the review thumbnail. */
        fun loadThumbnail(resolver: ContentResolver, uri: Uri): Bitmap? = try {
            // ImageDecoder applies the EXIF rotation CameraX writes into the JPEG.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val longest = maxOf(info.size.width, info.size.height)
                decoder.setTargetSampleSize((longest / THUMB_TARGET_PX).coerceAtLeast(1))
            }
        } catch (e: IOException) {
            Log.w(TAG, "Thumbnail decode failed", e)
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "Thumbnail not readable", e)
            null
        }
    }
}
