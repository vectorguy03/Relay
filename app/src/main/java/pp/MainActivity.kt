package pp
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContent { Look {
            Column(Modifier.safeDrawingPadding().padding(24.dp), Arrangement.spacedBy(16.dp, androidx.compose.ui.Alignment.CenterVertically)) {
                Text("PrivatePhone", style = MaterialTheme.typography.headlineLarge)
                Button({ startActivity(Intent(this@MainActivity, HostActivity::class.java)) }, Modifier.fillMaxWidth().height(72.dp)) { Text("This is the home phone (Host)") }
                FilledTonalButton({ startActivity(Intent(this@MainActivity, ControllerActivity::class.java)) }, Modifier.fillMaxWidth().height(72.dp)) { Text("Control the home phone") }
            }
        } }
    }
}
