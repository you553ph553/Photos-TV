package com.photocast.phone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.photocast.phone.ui.theme.EmeraldStatus
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.diag.LogLevel

@Composable
fun PhoneJournalContent(
  entries: List<LogEntry>,
  onClear: () -> Unit,
  onBack: () -> Unit,
) {
  BackHandler { onBack() }

  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    OutlinedButton(
      onClick = onBack,
      shape = RoundedCornerShape(10.dp),
      modifier = Modifier
        .height(48.dp)
        .testTag("journal_back_button"),
    ) {
      Icon(
        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(text = stringResource(id = R.string.action_back), style = MaterialTheme.typography.labelLarge)
    }

    OutlinedButton(
      onClick = onClear,
      enabled = entries.isNotEmpty(),
      shape = RoundedCornerShape(10.dp),
      modifier = Modifier
        .height(48.dp)
        .testTag("journal_clear_button"),
    ) {
      Icon(
        imageVector = Icons.Rounded.DeleteOutline,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(modifier = Modifier.width(6.dp))
      Text(text = stringResource(id = R.string.action_clear_journal), style = MaterialTheme.typography.labelLarge)
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(
      text = stringResource(id = R.string.journal_title),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Text(
      text = stringResource(id = R.string.journal_privacy_note),
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }

  if (entries.isEmpty()) {
    Card(
      shape = MaterialTheme.shapes.medium,
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text(
        text = stringResource(id = R.string.journal_empty),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(16.dp),
      )
    }
  } else {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      entries.forEach { entry ->
        val levelColor = when (entry.level) {
          LogLevel.INFO -> EmeraldStatus
          LogLevel.WARN -> MaterialTheme.colorScheme.secondary
          LogLevel.ERROR -> MaterialTheme.colorScheme.tertiary
        }
        Surface(
          shape = RoundedCornerShape(10.dp),
          color = MaterialTheme.colorScheme.surface,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "${entry.formattedTime()}  •  ${entry.source}",
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = levelColor,
              )
              Text(
                text = entry.level.name,
                style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                color = levelColor,
              )
            }
            Text(
              text = entry.message,
              style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
      }
    }
  }
}
