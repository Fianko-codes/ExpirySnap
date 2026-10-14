package dev.fianko.expirysnap.ui.scanner

import android.content.Context
import android.util.Log
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.fianko.expirysnap.camera.ScannerCamera
import dev.fianko.expirysnap.camera.TorchState
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.scan.ScanOutcome
import dev.fianko.expirysnap.domain.scan.parseScannedDates
import dev.fianko.expirysnap.ocr.TextRecognizer
import java.time.Clock
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ScanPhase {
  /** Waiting for the camera to open. */
  STARTING,
  /** Live preview; the user can capture. */
  READY,
  CAPTURING,
  /** Reading text from the captured image. */
  PROCESSING,
}

/** Why a scan didn't produce a date to confirm. Each is shown with "Try again" and "Enter manually". */
enum class ScanProblem {
  /** The camera couldn't be opened, or the device has none. Only "Enter manually" makes sense. */
  CAMERA_UNAVAILABLE,
  CAPTURE_FAILED,
  RECOGNITION_FAILED,
  /** No readable text: usually blur, glare or a dark image. */
  NO_TEXT,
  NO_DATES,
  /** Only manufacture or packing dates; these are never used as the item's date. */
  ONLY_PRODUCTION_DATES,
  /** Only impossible dates, e.g. 31/02/2027. */
  ONLY_INVALID_DATES,
}

data class ScannerUiState(
  val phase: ScanPhase = ScanPhase.STARTING,
  val torch: TorchState = TorchState(),
  /** Shown over the preview until the user retries or leaves. */
  val problem: ScanProblem? = null,
  /** What the parser found, for explaining [problem] (ignored and invalid dates, recognised text). */
  val details: DateScanResult? = null,
  /** One-shot: a scan with candidates to confirm. The screen navigates, then calls [ScannerViewModel.onResultHandled]. */
  val found: DateScanResult? = null,
) {
  val canCapture: Boolean
    get() = phase == ScanPhase.READY && problem == null && found == null

  val isBusy: Boolean
    get() = phase == ScanPhase.CAPTURING || phase == ScanPhase.PROCESSING
}

class ScannerViewModel(
  private val camera: ScannerCamera,
  private val recognizer: TextRecognizer,
  private val clock: () -> Clock,
  private val parseDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
  private val _uiState = MutableStateFlow(ScannerUiState())
  val uiState: StateFlow<ScannerUiState> = _uiState.asStateFlow()

  val surfaceRequest = camera.surfaceRequest

  private var scanJob: Job? = null

  init {
    viewModelScope.launch { camera.torch.collect { torch -> _uiState.update { it.copy(torch = torch) } } }
    // The preview is live exactly while the camera offers a surface; it briefly drops during
    // rotation and while the screen is in the background.
    viewModelScope.launch {
      camera.surfaceRequest.collect { request ->
        _uiState.update {
          when {
            request != null && it.phase == ScanPhase.STARTING -> it.copy(phase = ScanPhase.READY)
            request == null && it.phase == ScanPhase.READY -> it.copy(phase = ScanPhase.STARTING)
            else -> it
          }
        }
      }
    }
  }

  /**
   * Runs the camera for as long as the calling coroutine is active (the screen's composition). The
   * camera is released when the caller is cancelled, e.g. on navigating away.
   */
  suspend fun runCamera(context: Context, lifecycleOwner: LifecycleOwner) {
    try {
      camera.bind(context, lifecycleOwner)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, "Camera failed to start", e)
      _uiState.update { it.copy(problem = ScanProblem.CAMERA_UNAVAILABLE) }
    }
  }

  fun onTorchToggle() = camera.setTorch(!_uiState.value.torch.isOn)

  /** [surfaceX]/[surfaceY] are in camera-surface coordinates (from the viewfinder's transformer). */
  fun onTapToFocus(surfaceX: Float, surfaceY: Float): Boolean = camera.focusAt(surfaceX, surfaceY)

  /** [displayRotation] is the current `Surface.ROTATION_*` value. */
  fun capture(displayRotation: Int) {
    if (!_uiState.value.canCapture) return
    _uiState.update { it.copy(phase = ScanPhase.CAPTURING) }
    scanJob =
      viewModelScope.launch {
        val image =
          try {
            camera.capture(displayRotation)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "Capture failed", e)
            fail(ScanProblem.CAPTURE_FAILED)
            return@launch
          }
        _uiState.update { it.copy(phase = ScanPhase.PROCESSING) }
        val text =
          try {
            recognizer.recognize(image)
          } catch (e: CancellationException) {
            throw e
          } catch (e: Exception) {
            Log.w(TAG, "Text recognition failed", e)
            fail(ScanProblem.RECOGNITION_FAILED)
            return@launch
          }
        val today = LocalDate.now(clock())
        val result = withContext(parseDispatcher) { parseScannedDates(text, today) }
        _uiState.update {
          when (result.outcome) {
            ScanOutcome.FOUND -> it.copy(phase = ScanPhase.READY, found = result)
            ScanOutcome.NO_TEXT -> it.copy(phase = ScanPhase.READY, problem = ScanProblem.NO_TEXT, details = result)
            ScanOutcome.NO_DATES -> it.copy(phase = ScanPhase.READY, problem = ScanProblem.NO_DATES, details = result)
            ScanOutcome.ONLY_PRODUCTION_DATES ->
              it.copy(phase = ScanPhase.READY, problem = ScanProblem.ONLY_PRODUCTION_DATES, details = result)
            ScanOutcome.ONLY_INVALID_DATES ->
              it.copy(phase = ScanPhase.READY, problem = ScanProblem.ONLY_INVALID_DATES, details = result)
          }
        }
      }
  }

  /** Dismisses a problem and returns to the live preview. */
  fun onTryAgain() {
    _uiState.update {
      if (it.problem == ScanProblem.CAMERA_UNAVAILABLE) it else it.copy(problem = null, details = null)
    }
  }

  fun onResultHandled() {
    _uiState.update { it.copy(found = null) }
  }

  private fun fail(problem: ScanProblem) {
    _uiState.update { it.copy(phase = ScanPhase.READY, problem = problem, details = null) }
  }

  override fun onCleared() {
    scanJob?.cancel()
    recognizer.close()
  }

  private companion object {
    const val TAG = "ScannerViewModel"
  }
}
