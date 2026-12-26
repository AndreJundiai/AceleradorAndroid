package com.acelerador.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.acelerador.android.model.Status

val AppColors = darkColorScheme(
    primary = Color(0xFF00E5A0), onPrimary = Color(0xFF00251A),
    secondaryContainer = Color(0xFF1F4A3C), onSecondaryContainer = Color(0xFFE8EDF2),
    background = Color(0xFF0E1116), onBackground = Color(0xFFE8EDF2),
    surface = Color(0xFF0E1116), onSurface = Color(0xFFE8EDF2),
    surfaceVariant = Color(0xFF1A1F27), onSurfaceVariant = Color(0xFFAEB7C4),
    surfaceContainer = Color(0xFF151A21), surfaceContainerHigh = Color(0xFF1F2530),
    outline = Color(0xFF55606F), error = Color(0xFFFF8A94),
)

fun Status.color(): Color = when (this) {
    Status.OK -> Color(0xFF00E5A0)
    Status.WARN -> Color(0xFFFFC46B)
    Status.PROBLEM -> Color(0xFFFF8A94)
    Status.UNTESTED -> Color(0xFFAEB7C4)
}

@Composable fun Section(title: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth().padding(bottom = 12.dp), shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(16.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            content()
        }
    }
}

@Composable fun Note(text: String) =
    Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable fun Body(text: String, color: Color = MaterialTheme.colorScheme.onSurface) =
    Text(text, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = color)

@Composable fun StatusTag(s: Status) =
    Text(s.label, Modifier.background(s.color().copy(alpha = 0.16f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = s.color())

@Composable fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().padding(top = 10.dp).heightIn(min = 52.dp), enabled = enabled, shape = RoundedCornerShape(12.dp)) {
        Text(text, fontWeight = FontWeight.Bold)
    }

@Composable fun Secondary(text: String, modifier: Modifier = Modifier.fillMaxWidth(), enabled: Boolean = true, onClick: () -> Unit) =
    OutlinedButton(onClick, modifier.padding(top = 8.dp).heightIn(min = 48.dp), enabled = enabled, shape = RoundedCornerShape(12.dp)) {
        Text(text, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
    }
