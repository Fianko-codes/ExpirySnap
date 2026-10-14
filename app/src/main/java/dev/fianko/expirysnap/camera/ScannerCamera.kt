package dev.fianko.expirysnap.camera

import android.content.Context
import android.util.Size
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** The device has no usable back camera. */
class NoCameraException : Exception("No back camera available")

/** Thrown by [ScannerCamera.capture] when the camera isn't bound, e.g. while it is still opening. */
class CameraNotReadyException : Exception("Camera is not bound")

/**
 * The back camera's preview and still-capture use cases.
 *
 * Instances outlive configuration changes (they are owned by a ViewModel); [bind] attaches them to
 * the current screen's lifecycle and releases the camera when the caller's coroutine is cancelled.
 * Captures stay in memory: nothing is written to storage.
 */
class ScannerCamera {
  private val _surfaceRequest = MutableStateFlow<SurfaceRequest?>(null)

  /** The surface the viewfinder should render into; null while the camera is not bound. */
  val surfaceRequest: StateFlow<SurfaceRequest?> = _surfaceRequest.asStateFlow()

  private val _torch = MutableStateFlow(TorchState())
  val torch: StateFlow<TorchState> = _torch.asStateFlow()

  private var meteringPointFactory: SurfaceOrientedMeteringPointFactory? = null
  private var camera: Camera? = null

  private val aspectRatio =
    AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)

  private val preview =
    Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(aspectRatio).build()).build().apply {
      setSurfaceProvider { request ->
        _surfaceRequest.value = request
        meteringPointFactory =
          SurfaceOrientedMeteringPointFactory(request.resolution.width.toFloat(), request.resolution.height.toFloat())
      }
    }

  /**
   * About 3 MP: enough for small printed dates, without the memory and OCR time of a full-sensor
   * image.
   */
  private val imageCapture =
    ImageCapture.Builder()
      .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
      .setResolutionSelector(
        ResolutionSelector.Builder()
          .setAspectRatioStrategy(aspectRatio)
          .setResolutionStrategy(
            ResolutionStrategy(CAPTURE_TARGET_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
          )
          .build()
      )
      .build()

  /**
   * Binds the camera to [lifecycleOwner] and suspends until cancelled, then unbinds. CameraX itself
   * closes and reopens the camera as the lifecycle stops and starts.
   *
   * Throws [NoCameraException] or a CameraX exception if the camera can't be opened.
   */
  suspend fun bind(context: Context, lifecycleOwner: LifecycleOwner): Unit =
    // CameraX binding must happen on the main thread, but awaitInstance() can complete on a camera
    // thread on a cold start; confining the whole call keeps every step (and the unbind) on main.
    withContext(Dispatchers.Main.immediate) { bindOnMain(context, lifecycleOwner) }

  private suspend fun bindOnMain(context: Context, lifecycleOwner: LifecycleOwner) {
    val provider = ProcessCameraProvider.awaitInstance(context.applicationContext)
    try {
      if (!provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) throw NoCameraException()
      val bound = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
      camera = bound
      _torch.value = TorchState(isAvailable = bound.cameraInfo.hasFlashUnit(), isOn = false)
      awaitCancellation()
    } finally {
      provider.unbind(preview, imageCapture)
      camera = null
      meteringPointFactory = null
      _surfaceRequest.value = null
      _torch.value = TorchState()
    }
  }

  fun setTorch(on: Boolean) {
    val current = camera ?: return
    if (!_torch.value.isAvailable) return
    current.cameraControl.enableTorch(on)
    _torch.value = _torch.value.copy(isOn = on)
  }

  /**
   * Focuses and meters on a point in the surface's coordinate space (see the viewfinder's coordinate
   * transformer). Returns false if the camera doesn't support it.
   */
  fun focusAt(surfaceX: Float, surfaceY: Float): Boolean {
    val current = camera ?: return false
    val point = meteringPointFactory?.createPoint(surfaceX, surfaceY) ?: return false
    val action = FocusMeteringAction.Builder(point).build()
    if (!current.cameraInfo.isFocusMeteringSupported(action)) return false
    current.cameraControl.startFocusAndMetering(action)
    return true
  }

  /**
   * Captures one still image in memory. [targetRotation] is the display rotation
   * (`Surface.ROTATION_*`) so the reported rotation matches what the user sees.
   *
   * The caller owns the returned image and must close it.
   */
  suspend fun capture(targetRotation: Int): ImageProxy {
    if (camera == null) throw CameraNotReadyException()
    imageCapture.targetRotation = targetRotation
    return suspendCancellableCoroutine { continuation ->
      imageCapture.takePicture(
        DirectExecutor,
        object : ImageCapture.OnImageCapturedCallback() {
          override fun onCaptureSuccess(image: ImageProxy) {
            continuation.resume(image) { _, value, _ -> value.close() }
          }

          override fun onError(exception: ImageCaptureException) {
            continuation.resumeWithException(exception)
          }
        },
      )
    }
  }

  private companion object {
    val CAPTURE_TARGET_SIZE = Size(2048, 1536)

    /** Callbacks only resume a coroutine, so they can run on CameraX's own thread. */
    val DirectExecutor = Executor { it.run() }
  }
}

data class TorchState(val isAvailable: Boolean = false, val isOn: Boolean = false)
