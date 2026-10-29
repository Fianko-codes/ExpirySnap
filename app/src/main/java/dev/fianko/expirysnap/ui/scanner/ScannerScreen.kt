package dev.fianko.expirysnap.ui.scanner

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.SurfaceRequest
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.camera.TorchState
import dev.fianko.expirysnap.domain.scan.DateCandidate
import dev.fianko.expirysnap.domain.scan.DateLabel
import dev.fianko.expirysnap.domain.scan.DateScanResult
import dev.fianko.expirysnap.domain.scan.RejectReason
import dev.fianko.expirysnap.domain.scan.RejectedDate
import dev.fianko.expirysnap.domain.scan.ScannedDate
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import dev.fianko.expirysnap.ui.common.label
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Dims the preview outside the scanning guide. */
private val GuideScrim = Color.Black.copy(alpha = 0.55f)

/** Behind the top controls, so they and the status bar icons stay legible over any scene. */
private val ControlScrim = Color.Black.copy(alpha = 0.4f)

/** Over the preview while a photo is read or a problem is shown. */
private val BusyScrim = Color.Black.copy(alpha = 0.6f)

/** Width to height of the scanning guide: a date line plus its label. */
private const val GuideAspectRatio = 2.2f

private val CaptureButtonSize = 76.dp
private val FocusRingSize = 64.dp
private const val FocusRingMillis = 1_000L

/**
 * Camera scanner for printed dates.
 *
 * Asks for the camera permission on entry (the user has just chosen to scan), explains it if denied,
 * and otherwise shows the live preview with a capture button. A scan with dates is handed to
 * [onDatesFound] for mandatory confirmation; nothing is saved from here.
 */
@Composable
fun ScannerRoute(
  viewModel: ScannerViewModel,
  onDatesFound: (DateScanResult) -> Unit,
  onEnterManually: () -> Unit,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val activity = LocalActivity.current
  var hasPermission by remember { mutableStateOf(context.hasCameraPermission()) }
  // True while the system dialog is showing; the screen stays dark behind it. Starts true when
  // the request on entry is about to be made, so the explanation screen doesn't flash first.
  var requesting by rememberSaveable { mutableStateOf(!hasPermission) }
  // False once the system will no longer show its dialog ("Don't ask again", or denied twice).
  var canRequest by rememberSaveable { mutableStateOf(true) }
  var requestedOnEntry by rememberSaveable { mutableStateOf(false) }

  val permissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      requesting = false
      hasPermission = granted
      if (!granted) {
        canRequest = activity?.let { ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA) } ?: true
      }
    }

  fun request() {
    requesting = true
    permissionLauncher.launch(Manifest.permission.CAMERA)
  }

  // Picks up a permission granted in Settings, or revoked (including a one-time grant expiring),
  // while the app was in the background.
  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasPermission = context.hasCameraPermission() }

  LaunchedEffect(Unit) {
    if (!hasPermission && !requestedOnEntry) {
      requestedOnEntry = true
      request()
    }
  }

  when {
    hasPermission -> ScannerCameraRoute(viewModel, onDatesFound, onEnterManually, onClose)
    requesting -> Box(Modifier.fillMaxSize().background(Color.Black)) { CameraTopBar(torch = TorchState(), onClose = onClose, onTorchToggle = {}) }
    // Denied, or lost after being granted: explain, and offer the prompt or settings.
    else ->
      CameraPermissionScreen(
        canRequest = canRequest,
        onAllow = ::request,
        onOpenSettings = { context.openAppSettings() },
        onEnterManually = onEnterManually,
        onClose = onClose,
      )
  }
}

@Composable
private fun ScannerCameraRoute(
  viewModel: ScannerViewModel,
  onDatesFound: (DateScanResult) -> Unit,
  onEnterManually: () -> Unit,
  onClose: () -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val view = LocalView.current
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val surfaceRequest by viewModel.surfaceRequest.collectAsStateWithLifecycle()

  // Binds the camera for as long as this is composed; leaving the screen releases it.
  LaunchedEffect(lifecycleOwner) { viewModel.runCamera(context, lifecycleOwner) }

  val found = state.found
  LaunchedEffect(found) {
    if (found != null) {
      viewModel.onResultHandled()
      onDatesFound(found)
    }
  }

  LightSystemBarIcons()

  ScannerCameraScreen(
    state = state,
    surfaceRequest = surfaceRequest,
    onTapToFocus = viewModel::onTapToFocus,
    onTorchToggle = viewModel::onTorchToggle,
    onCapture = { viewModel.capture(view.display?.rotation ?: android.view.Surface.ROTATION_0) },
    onTryAgain = viewModel::onTryAgain,
    onEnterManually = onEnterManually,
    onClose = onClose,
  )
}

/** Light status and navigation bar icons over the dark camera UI, restored on leaving. */
@Composable
private fun LightSystemBarIcons() {
  val activity = LocalActivity.current ?: return
  val view = LocalView.current
  DisposableEffect(activity, view) {
    val controller = WindowCompat.getInsetsController(activity.window, view)
    val lightStatusBars = controller.isAppearanceLightStatusBars
    val lightNavigationBars = controller.isAppearanceLightNavigationBars
    controller.isAppearanceLightStatusBars = false
    controller.isAppearanceLightNavigationBars = false
    onDispose {
      controller.isAppearanceLightStatusBars = lightStatusBars
      controller.isAppearanceLightNavigationBars = lightNavigationBars
    }
  }
}

@Composable
private fun ScannerCameraScreen(
  state: ScannerUiState,
  surfaceRequest: SurfaceRequest?,
  onTapToFocus: (surfaceX: Float, surfaceY: Float) -> Boolean,
  onTorchToggle: () -> Unit,
  onCapture: () -> Unit,
  onTryAgain: () -> Unit,
  onEnterManually: () -> Unit,
  onClose: () -> Unit,
) {
  val coordinateTransformer = remember { MutableCoordinateTransformer() }
  var focusPoint by remember { mutableStateOf<Offset?>(null) }
  val canFocus by rememberUpdatedState(state.phase == ScanPhase.READY && state.problem == null)
  val currentOnTapToFocus by rememberUpdatedState(onTapToFocus)

  LaunchedEffect(focusPoint) {
    if (focusPoint != null) {
      delay(FocusRingMillis)
      focusPoint = null
    }
  }

  BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
    val isLandscape = maxWidth > maxHeight

    surfaceRequest?.let { request ->
      CameraXViewfinder(
        surfaceRequest = request,
        modifier =
          Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { tap ->
              if (!canFocus) return@detectTapGestures
              val surfacePoint = with(coordinateTransformer) { tap.transform() }
              if (currentOnTapToFocus(surfacePoint.x, surfacePoint.y)) focusPoint = tap
            }
          },
        coordinateTransformer = coordinateTransformer,
      )
    }

    ScanGuide(centerFraction = if (isLandscape) 0.5f else 0.42f, maxGuideWidth = if (isLandscape) maxWidth - 124.dp * 2 else maxWidth)

    focusPoint?.let { point -> FocusRing(point) }

    if (state.phase == ScanPhase.STARTING && state.problem == null) {
      CameraStatusOverlay(text = stringResource(R.string.scanner_starting), background = Color.Black, small = true)
    }

    if (state.isBusy) {
      CameraStatusOverlay(text = stringResource(R.string.scanner_reading), background = BusyScrim, small = false)
    }

    if (state.problem == null) {
      CaptureButton(
        enabled = state.canCapture,
        onClick = onCapture,
        modifier =
          Modifier.align(if (isLandscape) Alignment.CenterEnd else Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(end = if (isLandscape) 32.dp else 0.dp, bottom = if (isLandscape) 0.dp else 32.dp),
      )
    } else {
      Box(Modifier.fillMaxSize().background(BusyScrim))
    }

    CameraTopBar(torch = state.torch, onClose = onClose, onTorchToggle = onTorchToggle)

    state.problem?.let { problem ->
      ScanProblemCard(
        problem = problem,
        details = state.details,
        onTryAgain = onTryAgain,
        onEnterManually = onEnterManually,
        onClose = onClose,
        modifier =
          Modifier.align(Alignment.BottomCenter)
            .widthIn(max = 640.dp)
            .fillMaxWidth()
            // Keeps the close button reachable above a tall card.
            .heightIn(max = (maxHeight - 112.dp).coerceAtLeast(240.dp)),
      )
    }
  }
}

@Composable
private fun CameraTopBar(torch: TorchState, onClose: () -> Unit, onTorchToggle: () -> Unit) {
  CompositionLocalProvider(LocalContentColor provides Color.White) {
    Row(
      modifier =
        Modifier.fillMaxWidth()
          .background(ControlScrim)
          .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
          .padding(4.dp),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onClose) {
        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.scanner_close))
      }
      if (torch.isAvailable) {
        IconButton(onClick = onTorchToggle) {
          Icon(
            painter = painterResource(if (torch.isOn) R.drawable.ic_flash_on else R.drawable.ic_flash_off),
            contentDescription =
              stringResource(if (torch.isOn) R.string.scanner_torch_turn_off else R.string.scanner_torch_turn_on),
          )
        }
      }
    }
  }
}

/** Dims everything but a centered window for the date, with the instruction below it. */
@Composable
private fun ScanGuide(centerFraction: Float, maxGuideWidth: Dp) {
  BoxWithConstraints(Modifier.fillMaxSize()) {
    val guideWidth = min(min(maxWidth * 0.85f, maxGuideWidth), maxHeight * 0.45f * GuideAspectRatio)
    val guideHeight = guideWidth / GuideAspectRatio
    val guideTop = (maxHeight * centerFraction - guideHeight / 2).coerceAtLeast(0.dp)

    Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
      val topLeft = Offset((size.width - guideWidth.toPx()) / 2, guideTop.toPx())
      val guideSize = Size(guideWidth.toPx(), guideHeight.toPx())
      val corner = CornerRadius(16.dp.toPx())
      drawRect(GuideScrim)
      drawRoundRect(Color.Black, topLeft, guideSize, corner, blendMode = BlendMode.Clear)
      drawRoundRect(Color.White, topLeft, guideSize, corner, style = Stroke(width = 2.dp.toPx()))
    }

    Text(
      text = stringResource(R.string.scanner_guide),
      style = MaterialTheme.typography.bodyLarge,
      color = Color.White,
      textAlign = TextAlign.Center,
      modifier =
        Modifier.align(Alignment.TopCenter)
          .padding(top = guideTop + guideHeight + 16.dp, start = 24.dp, end = 24.dp)
          .background(ControlScrim, RoundedCornerShape(50))
          .padding(horizontal = 16.dp, vertical = 8.dp),
    )
  }
}

/** A static ring where the user tapped to focus. */
@Composable
private fun FocusRing(point: Offset) {
  Box(
    Modifier.offset {
        val radius = FocusRingSize.toPx() / 2
        IntOffset((point.x - radius).roundToInt(), (point.y - radius).roundToInt())
      }
      .size(FocusRingSize)
      .border(2.dp, Color.White, CircleShape)
  )
}

@Composable
private fun CameraStatusOverlay(text: String, background: Color, small: Boolean) {
  Box(Modifier.fillMaxSize().background(background), contentAlignment = Alignment.Center) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
      CircularProgressIndicator(
        color = Color.White,
        modifier = if (small) Modifier.size(32.dp) else Modifier,
        strokeWidth = if (small) 3.dp else 4.dp,
      )
      Spacer(Modifier.height(16.dp))
      Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = Color.White,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
      )
    }
  }
}

@Composable
private fun CaptureButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
  val description = stringResource(R.string.scanner_capture)
  val alpha = if (enabled) 1f else 0.38f
  Box(
    modifier =
      modifier
        .size(CaptureButtonSize)
        .clip(CircleShape)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = description }
        .border(4.dp, Color.White.copy(alpha = alpha), CircleShape)
        .padding(8.dp)
        .background(Color.White.copy(alpha = alpha), CircleShape)
  )
}

private data class ProblemCopy(@StringRes val title: Int, @StringRes val body: Int, val icon: ImageVector)

private fun ScanProblem.presentation(): ProblemCopy =
  when (this) {
    ScanProblem.CAMERA_UNAVAILABLE ->
      ProblemCopy(R.string.scanner_problem_camera_unavailable_title, R.string.scanner_problem_camera_unavailable_body, Icons.Outlined.Warning)
    ScanProblem.CAPTURE_FAILED ->
      ProblemCopy(R.string.scanner_problem_capture_failed_title, R.string.scanner_problem_capture_failed_body, Icons.Outlined.Warning)
    ScanProblem.RECOGNITION_FAILED ->
      ProblemCopy(
        R.string.scanner_problem_recognition_failed_title,
        R.string.scanner_problem_recognition_failed_body,
        Icons.Outlined.Warning,
      )
    ScanProblem.NO_TEXT ->
      ProblemCopy(R.string.scanner_problem_no_text_title, R.string.scanner_problem_no_text_body, Icons.Outlined.Info)
    ScanProblem.NO_DATES ->
      ProblemCopy(R.string.scanner_problem_no_dates_title, R.string.scanner_problem_no_dates_body, Icons.Outlined.Info)
    ScanProblem.ONLY_PRODUCTION_DATES ->
      ProblemCopy(R.string.scanner_problem_only_production_title, R.string.scanner_problem_only_production_body, Icons.Outlined.Info)
    ScanProblem.ONLY_INVALID_DATES ->
      ProblemCopy(R.string.scanner_problem_only_invalid_title, R.string.scanner_problem_only_invalid_body, Icons.Outlined.Info)
  }

/** Human name for a label printed on the package, e.g. "MFG" or "Use by". */
@Composable
private fun DateLabel.displayName(): String =
  when (this) {
    DateLabel.MANUFACTURED -> stringResource(R.string.scanner_label_manufactured)
    DateLabel.PACKED -> stringResource(R.string.scanner_label_packed)
    else -> checkNotNull(toDateType()).label()
  }

@Composable
private fun labelledDate(label: DateLabel?, printedText: String): String =
  if (label == null) printedText else stringResource(R.string.scanner_labelled_date, label.displayName(), printedText)

/**
 * Explains why a scan didn't produce a date, with what was found, and offers the next step. Not a
 * modal sheet: the top bar stays usable above it.
 */
@Composable
internal fun ScanProblemCard(
  problem: ScanProblem,
  details: DateScanResult?,
  onTryAgain: () -> Unit,
  onEnterManually: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val copy = problem.presentation()
  val title = stringResource(copy.title)
  val isFailure = problem == ScanProblem.CAMERA_UNAVAILABLE ||
    problem == ScanProblem.CAPTURE_FAILED ||
    problem == ScanProblem.RECOGNITION_FAILED
  val detailLines: List<String> =
    when (problem) {
      ScanProblem.ONLY_PRODUCTION_DATES -> details?.productionDates.orEmpty().map { labelledDate(it.label, it.printedText) }
      ScanProblem.ONLY_INVALID_DATES -> details?.rejected.orEmpty().map { labelledDate(it.label, it.printedText) }
      else -> emptyList()
    }
  val recognizedText = details?.recognizedText.orEmpty()
  var showText by rememberSaveable(problem) { mutableStateOf(false) }

  Surface(
    modifier = modifier.semantics { paneTitle = title },
    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(
      Modifier.verticalScroll(rememberScrollState())
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
        .padding(horizontal = 24.dp, vertical = 24.dp)
    ) {
      Icon(
        imageVector = copy.icon,
        contentDescription = null,
        tint = if (isFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
      )
      Spacer(Modifier.height(16.dp))
      Text(
        text = title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() },
      )
      Spacer(Modifier.height(8.dp))
      Text(
        text = stringResource(copy.body),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (detailLines.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Text(
          text =
            stringResource(
              if (problem == ScanProblem.ONLY_PRODUCTION_DATES) R.string.scanner_ignored_dates else R.string.scanner_invalid_dates
            ),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        detailLines.forEach { line ->
          Text(text = line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      if (recognizedText.isNotBlank()) {
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = { showText = !showText }, modifier = Modifier.offset(x = (-12).dp)) {
          Text(stringResource(if (showText) R.string.scanner_hide_text else R.string.scanner_show_text))
        }
        if (showText) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            SelectionContainer {
              Text(
                text = recognizedText,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()).padding(12.dp),
              )
            }
          }
        }
      }

      Spacer(Modifier.height(24.dp))
      if (problem == ScanProblem.CAMERA_UNAVAILABLE) {
        Button(onClick = onEnterManually, modifier = Modifier.fillMaxWidth()) {
          Text(stringResource(R.string.scanner_action_enter_manually))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
          Text(stringResource(R.string.scanner_action_close))
        }
      } else {
        Button(onClick = onTryAgain, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.action_retry)) }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onEnterManually, modifier = Modifier.fillMaxWidth()) {
          Text(stringResource(R.string.scanner_action_enter_manually))
        }
      }
    }
  }
}

/**
 * Explains why the camera is needed after the user declined it. When the system won't ask again,
 * the primary action opens the app's settings instead.
 */
@Composable
internal fun CameraPermissionScreen(
  canRequest: Boolean,
  onAllow: () -> Unit,
  onOpenSettings: () -> Unit,
  onEnterManually: () -> Unit,
  onClose: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
      IconButton(onClick = onClose, modifier = Modifier.padding(4.dp)) {
        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.scanner_close))
      }
      BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
        Column(
          modifier =
            Modifier.fillMaxWidth()
              .verticalScroll(rememberScrollState())
              .heightIn(min = maxHeight)
              .padding(horizontal = 24.dp, vertical = 16.dp),
          verticalArrangement = Arrangement.Center,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(
            modifier = Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              painter = painterResource(R.drawable.ic_photo_camera),
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.size(32.dp),
            )
          }
          Spacer(Modifier.height(24.dp))
          Text(
            text = stringResource(R.string.scanner_permission_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
          )
          Spacer(Modifier.height(8.dp))
          Text(
            text = stringResource(R.string.scanner_permission_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
          )
          Spacer(Modifier.height(24.dp))
          Column(Modifier.widthIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PermissionPoint(R.string.scanner_permission_point_purpose)
            PermissionPoint(R.string.scanner_permission_point_no_photos)
            PermissionPoint(R.string.scanner_permission_point_offline)
          }
          if (!canRequest) {
            Spacer(Modifier.height(24.dp))
            Text(
              text = stringResource(R.string.scanner_permission_blocked),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
              modifier = Modifier.widthIn(max = 400.dp),
            )
          }
          Spacer(Modifier.height(32.dp))
          val buttonModifier = Modifier.widthIn(max = 400.dp).fillMaxWidth()
          Button(onClick = if (canRequest) onAllow else onOpenSettings, modifier = buttonModifier) {
            Text(
              stringResource(if (canRequest) R.string.scanner_permission_allow else R.string.scanner_permission_open_settings)
            )
          }
          Spacer(Modifier.height(8.dp))
          OutlinedButton(onClick = onEnterManually, modifier = buttonModifier) {
            Text(stringResource(R.string.scanner_action_enter_manually))
          }
        }
      }
    }
  }
}

@Composable
private fun PermissionPoint(@StringRes text: Int) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Icon(
      imageVector = Icons.Filled.Check,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.primary,
      modifier = Modifier.size(20.dp),
    )
    Spacer(Modifier.width(12.dp))
    Text(text = stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
  }
}

private fun Context.hasCameraPermission(): Boolean =
  ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun Context.openAppSettings() {
  val intent =
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK.takeIf { this !is Activity } ?: 0)
  try {
    startActivity(intent)
  } catch (_: ActivityNotFoundException) {
    // No settings app to open; the user can still enter the date manually.
  }
}

// region Previews

@Preview(name = "Light", showBackground = true)
@Preview(name = "Dark", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES or Configuration.UI_MODE_TYPE_NORMAL)
private annotation class ScannerPreviews

@ScannerPreviews
@Composable
private fun PermissionPreview() {
  ExpirySnapTheme {
    CameraPermissionScreen(canRequest = true, onAllow = {}, onOpenSettings = {}, onEnterManually = {}, onClose = {})
  }
}

@ScannerPreviews
@Composable
private fun PermissionBlockedPreview() {
  ExpirySnapTheme {
    CameraPermissionScreen(canRequest = false, onAllow = {}, onOpenSettings = {}, onEnterManually = {}, onClose = {})
  }
}

private val PreviewDetails =
  DateScanResult(
    candidates = emptyList(),
    productionDates =
      listOf(DateCandidate(ScannedDate.Exact(LocalDate.of(2026, 8, 12)), DateLabel.MANUFACTURED, printedText = "12/08/2026")),
    rejected = listOf(RejectedDate("31/02/2027", DateLabel.USE_BY, RejectReason.NOT_A_CALENDAR_DATE)),
    recognizedText = "ORGANIC OATS\nMFG 12/08/2026\nBATCH L2231\nNET WT 500 g",
  )

@Composable
private fun PreviewProblem(problem: ScanProblem, details: DateScanResult? = PreviewDetails) {
  ExpirySnapTheme {
    Box(Modifier.background(Color.DarkGray).padding(top = 48.dp)) {
      ScanProblemCard(problem = problem, details = details, onTryAgain = {}, onEnterManually = {}, onClose = {})
    }
  }
}

@ScannerPreviews
@Composable
private fun ProductionDatesProblemPreview() = PreviewProblem(ScanProblem.ONLY_PRODUCTION_DATES)

@ScannerPreviews
@Composable
private fun InvalidDatesProblemPreview() = PreviewProblem(ScanProblem.ONLY_INVALID_DATES)

@ScannerPreviews
@Composable
private fun CameraUnavailableProblemPreview() = PreviewProblem(ScanProblem.CAMERA_UNAVAILABLE, details = null)

@ScannerPreviews
@Composable
private fun NoTextProblemPreview() = PreviewProblem(ScanProblem.NO_TEXT, details = null)

// endregion
