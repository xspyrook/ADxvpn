package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.DataSaverOn
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.GppMaybe
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.HomeStatsState
import com.example.ui.util.Formatters
import com.example.vpn.NetworkTransportType
import com.example.vpn.VpnConnectionState

@Composable
fun HomeScreen(
    stats: HomeStatsState,
    onToggleVpn: () -> Unit,
    onNavigateToActivity: () -> Unit,
    onNavigateToRules: () -> Unit,
    modifier: Modifier = Modifier
) {
    val connectionState = stats.vpnStatus.connectionState
    val isConnected = connectionState == VpnConnectionState.CONNECTED
    val isConnecting = connectionState == VpnConnectionState.CONNECTING

    val accentColor by animateColorAsState(
        targetValue = when (connectionState) {
            VpnConnectionState.CONNECTED -> MaterialTheme.colorScheme.primary
            VpnConnectionState.CONNECTING -> MaterialTheme.colorScheme.secondary
            VpnConnectionState.DISCONNECTED -> MaterialTheme.colorScheme.error
        },
        animationSpec = tween(350),
        label = "accentColor"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "shieldPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isConnected || isConnecting) 1.18f else 1.02f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Hero Protection Card with backdrop art and central Shield Power Button
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.extraLarge)
                    .border(
                        width = 1.dp,
                        color = accentColor.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.extraLarge
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_shield_backdrop_1796221914661),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )

                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xD907101C),
                                    Color(0xEB0A1628),
                                    Color(0xF508111E)
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Live status chip
                    Surface(
                        color = accentColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.border(
                            width = 1.dp,
                            color = accentColor.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(50)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (isConnected) Icons.Filled.GppGood else Icons.Filled.GppMaybe,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = when (connectionState) {
                                    VpnConnectionState.CONNECTED -> stringResource(R.string.status_protected)
                                    VpnConnectionState.CONNECTING -> stringResource(R.string.status_connecting)
                                    VpnConnectionState.DISCONNECTED -> stringResource(R.string.status_unprotected)
                                },
                                style = MaterialTheme.typography.labelLarge,
                                color = accentColor
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    // Central 1-Tap Shield Power Button
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(172.dp)
                    ) {
                        // Outer animated pulse ring
                        Box(
                            modifier = Modifier
                                .size(158.dp)
                                .scale(pulseScale)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = if (isConnected) 0.14f else 0.08f))
                        )
                        // Middle ring
                        Box(
                            modifier = Modifier
                                .size(136.dp)
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = if (isConnected) 0.24f else 0.12f))
                        )
                        // Core tappable button
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(114.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        colors = if (isConnected) {
                                            listOf(Color(0xFF00E5AA), Color(0xFF009B72))
                                        } else if (isConnecting) {
                                            listOf(Color(0xFF38BDF8), Color(0xFF0284C7))
                                        } else {
                                            listOf(Color(0xFF28384E), Color(0xFF172334))
                                        }
                                    )
                                )
                                .border(
                                    width = 2.dp,
                                    color = accentColor.copy(alpha = 0.85f),
                                    shape = CircleShape
                                )
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = if (isConnected) {
                                        stringResource(R.string.action_disable_protection)
                                    } else {
                                        stringResource(R.string.action_enable_protection)
                                    },
                                    onClick = onToggleVpn
                                )
                                .testTag("vpn_toggle_button")
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = if (isConnected) Icons.Filled.Shield else Icons.Filled.PowerSettingsNew,
                                    contentDescription = if (isConnected) {
                                        stringResource(R.string.action_disable_protection)
                                    } else {
                                        stringResource(R.string.action_enable_protection)
                                    },
                                    tint = Color.White,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = if (isConnected) "إيقاف" else if (isConnecting) "انتظر" else "تشغيل",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    Text(
                        text = if (isConnected) {
                            stringResource(R.string.status_protected_desc)
                        } else {
                            stringResource(R.string.status_unprotected_desc)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1),
                        textAlign = TextAlign.Center
                    )

                    stats.vpnStatus.lastError?.let { errorMsg ->
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = errorMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // 2x2 Live Metrics Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricKpiCard(
                    title = stringResource(R.string.metric_blocked_ads),
                    value = Formatters.formatNumber(stats.blockedAdsCount),
                    icon = Icons.Filled.Block,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f)
                )
                MetricKpiCard(
                    title = stringResource(R.string.metric_blocked_trackers),
                    value = Formatters.formatNumber(stats.blockedTrackersCount),
                    icon = Icons.Filled.PrivacyTip,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricKpiCard(
                    title = stringResource(R.string.metric_data_saved),
                    value = Formatters.formatBytes(stats.totalBytesSaved),
                    icon = Icons.Filled.DataSaverOn,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                MetricKpiCard(
                    title = stringResource(R.string.metric_total_queries),
                    value = Formatters.formatNumber(stats.totalQueriesCount),
                    icon = Icons.Filled.QueryStats,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Engine Details Card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        shape = MaterialTheme.shapes.large
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.card_engine_details),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    EngineDetailRow(
                        icon = Icons.Filled.Dns,
                        label = stringResource(R.string.label_dns_protocol),
                        value = stats.vpnStatus.activeDnsServer.titleAr
                    )

                    EngineDetailRow(
                        icon = Icons.Filled.Rule,
                        label = stringResource(R.string.label_active_rules),
                        value = "${Formatters.formatNumber(stats.activeDomainCount)} نطاق"
                    )

                    val (netIcon, netLabel) = when (stats.vpnStatus.networkType) {
                        NetworkTransportType.WIFI -> Icons.Filled.Wifi to stringResource(R.string.network_wifi)
                        NetworkTransportType.CELLULAR -> Icons.Filled.CellTower to stringResource(R.string.network_cellular)
                        NetworkTransportType.OTHER -> Icons.Filled.Wifi to stringResource(R.string.network_other)
                        NetworkTransportType.OFFLINE -> Icons.Filled.WifiOff to stringResource(R.string.network_offline)
                    }
                    EngineDetailRow(
                        icon = netIcon,
                        label = stringResource(R.string.label_network_state),
                        value = netLabel
                    )
                }
            }

            // Quick Navigation Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FilledTonalButton(
                    onClick = onNavigateToActivity,
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_open_activity_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.QueryStats,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.activity_title))
                }

                FilledTonalButton(
                    onClick = onNavigateToRules,
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_open_rules_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Rule,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = stringResource(R.string.nav_rules))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun MetricKpiCard(
    title: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.border(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
            shape = MaterialTheme.shapes.large
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.14f))
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(20.dp)
                )
            }

            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EngineDetailRow(
    icon: ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
