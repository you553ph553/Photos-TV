package com.photocast.phone

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.photocast.shared.diag.PhotoCastLog
import com.photocast.shared.security.PairingQrPayload
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Scanner QR hors ligne (CameraX + ZXing).
 * Aucune donnée n'est envoyée vers le cloud ; seul le format local photocast:// est accepté.
 */
@Composable
fun PhoneQrScannerScreen(
  onQrScanned: (String) -> String?,
  onClose: () -> Unit,
) {
  BackHandler { onClose() }

  val context = LocalContext.current
  var hasCameraPermission by remember {
    mutableStateOf(
      ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    )
  }
  var permissionRequested by remember { mutableStateOf(false) }
  var scanError by remember { mutableStateOf<String?>(null) }

  val permissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    hasCameraPermission = granted
    permissionRequested = true
  }

  LaunchedEffect(Unit) {
    if (!hasCameraPermission && !permissionRequested) {
      permissionRequested = true
      permissionLauncher.launch(Manifest.permission.CAMERA)
    }
  }

  Column(
    verticalArrangement = Arrangement.spacedBy(16.dp),
    modifier = Modifier
      .fillMaxWidth()
      .testTag("qr_scanner_screen"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = stringResource(id = R.string.qr_scanner_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onBackground,
      )
      OutlinedButton(
        onClick = onClose,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
          .height(48.dp)
          .testTag("qr_scanner_close_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = stringResource(id = R.string.action_cancel), style = MaterialTheme.typography.labelLarge)
      }
    }

    if (!hasCameraPermission) {
      Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(14.dp),
          modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        ) {
          Icon(
            imageVector = Icons.Rounded.QrCodeScanner,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
          )
          Text(
            text = stringResource(id = R.string.qr_camera_permission_rationale),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
          )
          Button(
            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp)
              .testTag("qr_camera_permission_button"),
          ) {
            Text(
              text = stringResource(id = R.string.qr_camera_permission_action),
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }
      }
    } else {
      val invalidQrLabel = stringResource(id = R.string.qr_invalid_code)
      Text(
        text = stringResource(id = R.string.qr_scanner_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
          .fillMaxWidth()
          .aspectRatio(3f / 4f)
          .clip(RoundedCornerShape(22.dp))
          .background(Color.Black),
      ) {
        QrCameraPreview(
          onPayloadDetected = { raw ->
            val parsed = PairingQrPayload.parse(raw)
            if (parsed == null) {
              scanError = invalidQrLabel
              false
            } else {
              val error = onQrScanned(raw)
              if (error != null) {
                scanError = error
                false
              } else {
                true
              }
            }
          },
        )

        // Cadre de visée épuré
        Box(
          modifier = Modifier
            .size(220.dp)
            .border(
              width = 3.dp,
              color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
              shape = RoundedCornerShape(20.dp),
            ),
        )
      }

      val err = scanError
      if (err != null) {
        Text(
          text = err,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.tertiary,
          textAlign = TextAlign.Center,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}

@Composable
private fun QrCameraPreview(
  onPayloadDetected: (String) -> Boolean,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val previewView = remember {
    PreviewView(context).apply {
      scaleType = PreviewView.ScaleType.FILL_CENTER
    }
  }
  val handled = remember { AtomicBoolean(false) }
  val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
  val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
  val reader = remember {
    MultiFormatReader().apply {
      setHints(
        mapOf(
          DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
          DecodeHintType.TRY_HARDER to true,
        )
      )
    }
  }

  DisposableEffect(lifecycleOwner, previewView) {
    val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
    var cameraProvider: ProcessCameraProvider? = null
    var lastRejectedTimeMs = 0L

    cameraProviderFuture.addListener(
      {
        runCatching {
          val provider = cameraProviderFuture.get()
          cameraProvider = provider

          val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
          }

          val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .also { imageAnalysis ->
              imageAnalysis.setAnalyzer(analyzerExecutor) { imageProxy ->
                if (handled.get()) {
                  imageProxy.close()
                  return@setAnalyzer
                }
                val text = decodeQrFromImageProxy(imageProxy, reader)
                if (text != null) {
                  val now = System.currentTimeMillis()
                  if (now - lastRejectedTimeMs > 1_200L) {
                    lastRejectedTimeMs = now
                    mainExecutor.execute {
                      if (!handled.get() && onPayloadDetected(text)) {
                        handled.set(true)
                      }
                    }
                  }
                }
              }
            }

          provider.unbindAll()
          provider.bindToLifecycle(
            lifecycleOwner,
            CameraSelector.DEFAULT_BACK_CAMERA,
            preview,
            analysis,
          )
        }.onFailure { err ->
          PhotoCastLog.error("QR", "Impossible d’ouvrir la caméra", err)
        }
      },
      mainExecutor,
    )

    onDispose {
      runCatching { cameraProvider?.unbindAll() }
      analyzerExecutor.shutdownNow()
    }
  }

  AndroidView(
    factory = { previewView },
    modifier = Modifier.fillMaxSize(),
  )
}

private fun decodeQrFromImageProxy(
  imageProxy: ImageProxy,
  reader: MultiFormatReader,
): String? {
  return try {
    val plane = imageProxy.planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val data = ByteArray(buffer.remaining())
    buffer.get(data)
    val width = imageProxy.width
    val height = imageProxy.height
    val rowStride = plane.rowStride

    val yData = if (rowStride == width) {
      data
    } else {
      val compact = ByteArray(width * height)
      for (y in 0 until height) {
        val srcOffset = y * rowStride
        if (srcOffset + width <= data.size) {
          System.arraycopy(data, srcOffset, compact, y * width, width)
        }
      }
      compact
    }

    val source = PlanarYUVLuminanceSource(
      yData,
      width,
      height,
      0,
      0,
      width,
      height,
      false,
    )
    val bitmap = BinaryBitmap(HybridBinarizer(source))
    reader.decodeWithState(bitmap)?.text
  } catch (_: Exception) {
    null
  } finally {
    reader.reset()
    imageProxy.close()
  }
}
