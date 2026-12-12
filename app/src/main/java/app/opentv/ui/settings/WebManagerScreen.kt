/*
 * This file is part of OpenTV.
 * Copyright (C) 2026 The OpenTV Contributors
 * Licensed under the GNU General Public License v3.0 or later.
 */
package app.opentv.ui.settings

import app.opentv.ui.theme.tvFocus
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import app.opentv.ui.theme.SettingsMetrics
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.opentv.R
import app.opentv.pairing.ManagerServer
import app.opentv.pairing.QrCodes
import app.opentv.ui.WebManagerViewModel

/**
 * "Manage your channels from your phone or laptop."
 *
 * Shows a QR code and a short URL pointing at a web server running on this television. Opening it on
 * a phone or laptop on the same wifi gives a proper page — real keyboard and mouse — to browse,
 * hide, favourite, rename and reorder channels, writing straight to this device's database. See
 * [ManagerServer] for why it works locally rather than through a website, and for the security
 * model (192-bit URL token, LAN-only, only ever shown on this screen).
 */
@Composable
fun WebManagerScreen(
    onBack: () -> Unit,
    viewModel: WebManagerViewModel = viewModel(),
) {
    val state by viewModel.state.collectAsState()

    DisposableEffect(Unit) {
        viewModel.start()
        onDispose {
            // Never leave a socket listening on someone's home network after they've left.
            viewModel.stop()
        }
    }

    Box(Modifier.fillMaxSize().padding(SettingsMetrics.inset), contentAlignment = Alignment.Center) {
        when (val current = state) {
            is ManagerServer.State.Listening -> Listening(current.session, onBack)

            is ManagerServer.State.Failed -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    stringResource(R.string.webmanager_stopped),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    current.reason,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = { viewModel.start() }, modifier = Modifier.tvFocus()) { Text(stringResource(R.string.common_try_again)) }
                }
            }

            ManagerServer.State.Idle -> CircularProgressIndicator()
        }
    }
}

@Composable
internal fun Listening(session: ManagerServer.Session, onBack: () -> Unit) {
    val qr = remember(session.url) { QrCodes.render(session.url, QR_SIZE_PX) }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("web-manager-content")) {
        val qrSize = (maxWidth * .3f).coerceIn(120.dp, 168.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.webmanager_title), style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(SettingsMetrics.gap))
            Text(stringResource(R.string.webmanager_desc), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(SettingsMetrics.gap))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                if (qr != null) Image(qr.asImageBitmap(), stringResource(R.string.webmanager_qr_desc),
                    Modifier.size(qrSize).testTag("web-manager-qr").clip(RoundedCornerShape(6.dp))
                        .background(Color.White).padding(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.webmanager_open_browser), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(SettingsMetrics.smallGap))
                    Text(session.url, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(SettingsMetrics.gap))
                    Text(stringResource(R.string.webmanager_local_only), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(SettingsMetrics.gap))
        }
    }
}

private const val QR_SIZE_PX = 600
