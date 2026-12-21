package com.photocast.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.photocast.shared.diag.LogEntry
import com.photocast.shared.diag.LogLevel
import com.photocast.tv.ui.theme.TvEmerald

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun TvJournalScreen(
  entries: List<LogEntry>,
  onClear: () -> Unit,
  onBack: () -> Unit,
) {
  BackHandler { onBack() }

  val backFocus = remember { FocusRequester() }
  LaunchedEffect(Unit) { backFocus.requestFocus() }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .padding(horizontal = 40.dp, vertical = 28.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column {
        Text(
          text = stringResource(id = R.string.tv_journal_title),
          style = MaterialTheme.typography.headlineSmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = stringResource(id = R.string.tv_journal_privacy_note),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(
          onClick = onClear,
          enabled = entries.isNotEmpty(),
          colors = ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier.testTag("tv_journal_clear_button"),
        ) {
          Icon(imageVector = Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(text = stringResource(id = R.string.tv_action_clear_journal), style = MaterialTheme.typography.labelLarge)
        }

        Button(
          onClick = onBack,
          colors = ButtonDefaults.colors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground,
            focusedContainerColor = MaterialTheme.colorScheme.primary,
            focusedContentColor = MaterialTheme.colorScheme.onPrimary,
          ),
          modifier = Modifier
            .focusRequester(backFocus)
            .testTag("tv_journal_back_button"),
        ) {
          Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(text = stringResource(id = R.string.tv_action_back), style = MaterialTheme.typography.labelLarge)
        }
      }
    }

    if (entries.isEmpty()) {
      Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = stringResource(id = R.string.tv_journal_empty),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        items(items = entries, key = { it.id }) { entry ->
          val levelColor = when (entry.level) {
            LogLevel.INFO -> TvEmerald
            LogLevel.WARN -> MaterialTheme.colorScheme.secondary
            LogLevel.ERROR -> MaterialTheme.colorScheme.tertiary
          }
          Surface(
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(10.dp),
            border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.border.copy(alpha = 0.6f))),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp),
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
                color = MaterialTheme.colorScheme.onBackground,
              )
            }
          }
        }
      }
    }
  }
}
