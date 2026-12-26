package com.photocast.tv

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.security.PairingQrPayload

/**
 * Carte QR code haute netteté optimisée pour la lecture sur TV depuis un téléphone.
 * Rendu sans lissage (FilterQuality.None) sur fond blanc contrasté avec marge de sécurité.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvQrCodeCard(
  payload: String,
  caption: String,
  contentDescription: String,
  qrSize: Dp = 196.dp,
  testTag: String = "tv_qr_code_card",
  modifier: Modifier = Modifier,
) {
  val qrBitmap = remember(payload) {
    runCatching {
      val matrix = PairingQrPayload.encodeQrMatrix(payload, margin = 1)
      val pixels = IntArray(matrix.width * matrix.height)
      for (y in 0 until matrix.height) {
        val offset = y * matrix.width
        for (x in 0 until matrix.width) {
          pixels[offset + x] = if (matrix.isDark(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
        }
      }
      Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.RGB_565)
    }.getOrNull()
  }

  Surface(
    colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    shape = RoundedCornerShape(24.dp),
    border = Border(BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f))),
    modifier = modifier.testTag(testTag),
  ) {
    Column(
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
      Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
          .size(qrSize)
          .clip(RoundedCornerShape(14.dp))
          .background(Color.White)
          .padding(10.dp),
      ) {
        if (qrBitmap != null) {
          Image(
            bitmap = qrBitmap.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            filterQuality = FilterQuality.None,
            modifier = Modifier.size(qrSize - 20.dp),
          )
        }
      }
      Text(
        text = caption,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onBackground,
        textAlign = TextAlign.Center,
      )
    }
  }
}
