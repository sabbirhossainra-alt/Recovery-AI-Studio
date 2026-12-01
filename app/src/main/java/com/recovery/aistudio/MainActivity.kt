package com.recovery.aistudio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RecoveryStudio() }
    }
}

private val bg = Color(0xFF090B10)
private val panel = Color(0xFF151923)
private val accent = Color(0xFF8B5CF6)
private val muted = Color(0xFF9299AA)

@Composable
fun RecoveryStudio() {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = bg,
            surface = panel,
            primary = accent
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(bg)
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("RECOVERY", color = Color.White,
                        fontSize = 22.sp, fontWeight = FontWeight.Black)
                    Text("AI STUDIO", color = accent,
                        fontSize = 11.sp, letterSpacing = 4.sp)
                }
                Text("✦  STUDIO", color = muted, fontSize = 12.sp)
            }

            Spacer(Modifier.height(30.dp))

            Text("Your creative space",
                color = Color.White, fontSize = 25.sp,
                fontWeight = FontWeight.Bold)
            Text("Make stories move.",
                color = muted, fontSize = 14.sp)

            Spacer(Modifier.height(22.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .background(panel, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("✦", color = accent, fontSize = 36.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("START A NEW PROJECT",
                        color = Color.White, fontWeight = FontWeight.Bold)
                    Text("Import footage · Voice · Create",
                        color = muted, fontSize = 12.sp)
                }
            }

            Spacer(Modifier.height(18.dp))

            Button(
                onClick = { },
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent)
            ) {
                Text("+   Create Project",
                    fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(28.dp))

            Text("AI TOOLS", color = muted,
                fontSize = 12.sp, letterSpacing = 2.sp)
            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ToolCard("✂", "Auto Cut", Modifier.weight(1f))
                ToolCard("♫", "Audio Trace", Modifier.weight(1f))
                ToolCard("◈", "Scene Match", Modifier.weight(1f))
            }

            Spacer(Modifier.height(24.dp))

            Text("RECENT PROJECTS",
                color = muted, fontSize = 12.sp,
                letterSpacing = 2.sp)
            Spacer(Modifier.height(10.dp))

            Box(
                Modifier.fillMaxWidth()
                    .background(panel, RoundedCornerShape(16.dp))
                    .padding(16.dp)
            ) {
                Text("No projects yet",
                    color = Color.White, fontWeight = FontWeight.Medium)
            }

            Spacer(Modifier.weight(1f))

            Text("RECOVERY AI STUDIO  •  BUILD 001",
                modifier = Modifier.align(Alignment.CenterHorizontally),
                color = Color(0xFF555D70), fontSize = 10.sp)
        }
    }
}

@Composable
fun ToolCard(icon: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .height(100.dp)
            .background(panel, RoundedCornerShape(16.dp))
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(icon, fontSize = 24.sp, color = accent)
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 11.sp)
    }
}
