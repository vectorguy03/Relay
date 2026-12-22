package pp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable fun Look(content: @Composable () -> Unit) = MaterialTheme(darkColorScheme(
    primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF00214D), background = Color.Black, surface = Color.Black,
    surfaceVariant = Color(0xFF16181D), surfaceContainer = Color(0xFF101216), surfaceContainerHighest = Color(0xFF16181D),
    secondaryContainer = Color(0xFF23344F))) { Surface(Modifier.fillMaxSize(), content = content) }

@Composable fun Panel(title: String, body: @Composable ColumnScope.() -> Unit) =
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(Modifier.padding(20.dp), Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium); body()
        }
    }

@Composable fun Header(title: String, status: String, on: Boolean) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Text("● $status", color = if (on) Color(0xFF66D58C) else Color(0xFF9AA0A6), style = MaterialTheme.typography.bodyMedium)
    }
}
