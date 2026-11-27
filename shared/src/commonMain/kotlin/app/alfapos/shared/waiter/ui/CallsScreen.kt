package app.alfapos.shared.waiter.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.alfapos.shared.ui.Banner
import app.alfapos.shared.ui.Palette
import app.alfapos.shared.ui.PhoneHeader
import app.alfapos.shared.ui.PrimaryButton
import app.alfapos.shared.waiter.WaiterCall
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Masalardan gələn cavabsız çağırışlar (kassanın qırmızı siqnal ekranı, telefonda siyahı kimi).
 * "Gördüm" çağırışı hamı üçün bağlayır (dashboard/waiter-calls/ack). Siyahı 5 saniyədən bir yenilənir.
 */
@Composable
fun CallsScreen(state: WaiterState) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(state.foreground) {
        while (state.foreground) {
            state.pollCalls()
            delay(5_000)
        }
    }
    Column(Modifier.fillMaxSize().background(Palette.Page).systemBarsPadding()) {
        PhoneHeader("Çağırışlar", if (state.calls.isEmpty()) "Cavabsız çağırış yoxdur" else "${state.calls.size} masa çağırır", onBack = { state.back() })
        state.error?.let { Banner(it, error = true) }
        if (state.calls.isEmpty()) {
            Text(
                "Hazırda heç bir masa çağırmır.", color = Palette.Zinc500, fontSize = 16.sp, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(24.dp),
            )
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(state.calls, key = { it.id }) { call -> CallRow(call) { scope.launch { state.ackCalls(listOf(call)) } } }
        }
        if (state.calls.size > 1) {
            Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
                PrimaryButton("Hamısını bağla", Modifier.fillMaxWidth(), icon = Icons.Filled.DoneAll) { scope.launch { state.ackCalls(state.calls) } }
            }
        }
    }
}

@Composable
private fun CallRow(call: WaiterCall, onAck: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Palette.Red50).border(2.dp, Palette.Red600.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp).testTag("call_${call.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.NotificationsActive, null, tint = Palette.Red600, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(call.title, fontSize = 20.sp, fontWeight = FontWeight.Black, color = Palette.Ink)
            Text(
                listOfNotNull(call.floor?.takeIf { it.isNotBlank() }, call.time, if (call.minutes > 0) "${call.minutes} dəq gözləyir" else "indicə").joinToString(" · "),
                fontSize = 14.sp, color = Palette.Zinc500,
            )
        }
        PrimaryButton("Gördüm", onClick = onAck)
    }
}
