package com.henry.budgetmvp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.composables.icons.lucide.*
import com.henry.budgetmvp.data.PayeeRule
import com.henry.budgetmvp.service.NotificationCapturePrefs
import com.henry.budgetmvp.ui.theme.CoralSoft
import com.henry.budgetmvp.ui.theme.MintAccent
import com.henry.budgetmvp.ui.theme.MintOnAccent
import com.henry.budgetmvp.ui.theme.NavyCardBorder
import com.henry.budgetmvp.ui.theme.NavyCardSurface
import com.henry.budgetmvp.ui.theme.NavyHeader
import com.henry.budgetmvp.ui.theme.NavyTextMuted
import com.henry.budgetmvp.ui.theme.NavyTrack
import com.henry.budgetmvp.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    pendingCaptureCount: Int = 0,
    payeeRules: List<PayeeRule> = emptyList(),
    onDeletePayeeRule: (PayeeRule) -> Unit = {},
    onNavigateToReconcile: () -> Unit = {},
    onOpenGuidedSetup: () -> Unit = {},
    onStartAppTour: () -> Unit = {},
    onInjectSampleCapture: () -> Unit = {},
    onNavigateBack: () -> Unit = {},
    onNavigateToHousehold: () -> Unit,
    onStartFromScratch: () -> Unit,
    onClearAllTransactions: () -> Unit = {},
    onManualSync: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showResetDialog by remember { mutableStateOf(false) }
    var showClearTransactionsDialog by remember { mutableStateOf(false) }
    var notificationCaptureEnabled by remember { mutableStateOf(NotificationCapturePrefs.isEnabled(context)) }
    var hasNotificationAccess by remember { mutableStateOf(NotificationCapturePrefs.hasSystemPermission(context)) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationCapturePrefs.hasSystemPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Midnight Navy Top App Bar (Matches Budget, Home, Calendar & Transactions)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(NavyHeader)
                .statusBarsPadding()
                .padding(start = 8.dp, end = 20.dp, top = 6.dp, bottom = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onNavigateBack) {
                    Icon(
                        imageVector = Lucide.ArrowLeft,
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "APP SETTINGS",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Black,
                    color = Color.White,
                    letterSpacing = 0.8.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // --- APPEARANCE / THEME SECTION ---
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = NavyCardSurface,
                border = BorderStroke(1.dp, NavyCardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Lucide.Palette,
                            contentDescription = null,
                            tint = MintAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "APPEARANCE",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MintAccent,
                            letterSpacing = 0.6.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val modes = ThemeMode.entries
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(NavyTrack.copy(alpha = 0.65f))
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        modes.forEach { mode ->
                            val selected = themeMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) MintAccent else Color.Transparent)
                                    .clickable { onThemeModeChange(mode) }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                    color = if (selected) MintOnAccent else NavyTextMuted
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Match your phone's theme automatically or lock Light / Dark mode.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyTextMuted
                    )
                }
            }

            // --- BANK RECONCILIATION & NOTIFICATION CAPTURE SECTION ---
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = NavyCardSurface,
                border = BorderStroke(1.dp, NavyCardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Lucide.BellRing,
                            contentDescription = null,
                            tint = MintAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "BANK RECONCILIATION & ALERTS",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.ExtraBold,
                            color = MintAccent,
                            letterSpacing = 0.6.sp
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = "Auto-Capture Bank Alerts",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = if (hasNotificationAccess && notificationCaptureEnabled) {
                                    "Active • Reads bank & wallet purchase notifications on-device"
                                } else if (!hasNotificationAccess) {
                                    "Requires Android Notification Access (stays 100% on-device)"
                                } else {
                                    "Paused • Turn on to queue purchase alerts for 1-tap approval"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = NavyTextMuted
                            )
                        }
                        Switch(
                            checked = notificationCaptureEnabled && hasNotificationAccess,
                            onCheckedChange = { enabled ->
                                if (enabled && !hasNotificationAccess) {
                                    NotificationCapturePrefs.setEnabled(context, true)
                                    notificationCaptureEnabled = true
                                    NotificationCapturePrefs.openSystemListenerSettings(context)
                                } else {
                                    notificationCaptureEnabled = enabled
                                    NotificationCapturePrefs.setEnabled(context, enabled)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MintOnAccent,
                                checkedTrackColor = MintAccent,
                                uncheckedThumbColor = NavyTextMuted,
                                uncheckedTrackColor = NavyTrack
                            )
                        )
                    }

                    if (!hasNotificationAccess) {
                        OutlinedButton(
                            onClick = {
                                NotificationCapturePrefs.setEnabled(context, true)
                                notificationCaptureEnabled = true
                                NotificationCapturePrefs.openSystemListenerSettings(context)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MintAccent),
                            border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.5f))
                        ) {
                            Icon(Lucide.ShieldCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Grant Android Notification Access", fontWeight = FontWeight.Bold)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onNavigateToReconcile,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintAccent,
                                contentColor = MintOnAccent
                            )
                        ) {
                            Icon(Lucide.Scale, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (pendingCaptureCount > 0) "Reconcile ($pendingCaptureCount)" else "Reconcile & PDF",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        OutlinedButton(
                            onClick = onInjectSampleCapture,
                            modifier = Modifier.height(46.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                            border = BorderStroke(1.dp, NavyCardBorder)
                        ) {
                            Icon(Lucide.Sparkles, contentDescription = null, tint = MintAccent, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(5.dp))
                            Text("Test Alert", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenGuidedSetup,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MintAccent),
                        border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.5f))
                    ) {
                        Icon(Lucide.WandSparkles, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Run 3-Month Guided Budget Setup", fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = onStartAppTour,
                        modifier = Modifier.fillMaxWidth().height(44.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                        border = BorderStroke(1.dp, NavyCardBorder)
                    ) {
                        Icon(Lucide.Compass, contentDescription = null, tint = MintAccent, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Replay Interactive App Tour", fontWeight = FontWeight.SemiBold)
                    }

                    if (payeeRules.isNotEmpty()) {
                        var showAllPayeeRules by remember { mutableStateOf(false) }
                        val displayedRules = if (showAllPayeeRules) payeeRules else payeeRules.take(15)
                        HorizontalDivider(color = NavyCardBorder)
                        Text(
                            text = "SAVED PAYEE RULES (${payeeRules.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MintAccent
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            displayedRules.forEach { rule ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = rule.cleanPayeeName.ifBlank { rule.matchText },
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                        Text(
                                            text = "Contains \"${rule.matchText}\" → ${rule.defaultItemName.ifBlank { "Auto" }}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = NavyTextMuted
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeletePayeeRule(rule) },
                                        modifier = Modifier.size(36.dp)
                                    ) {
                                        Icon(
                                            imageVector = Lucide.Trash2,
                                            contentDescription = "Delete Rule",
                                            tint = CoralSoft,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                            if (payeeRules.size > 15) {
                                TextButton(
                                    onClick = { showAllPayeeRules = !showAllPayeeRules },
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text(
                                        text = if (showAllPayeeRules) "Show Fewer Rules" else "Show All ${payeeRules.size} Rules",
                                        color = MintAccent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // --- HOUSEHOLD SECTION ---
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = NavyCardSurface,
                border = BorderStroke(1.dp, NavyCardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "HOUSEHOLD",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MintAccent,
                        letterSpacing = 0.6.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = onNavigateToHousehold,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = NavyTrack,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Lucide.Users, contentDescription = null, tint = MintAccent)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("MANAGE HOUSEHOLD MEMBERS", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Invite a spouse or family member to share this budget and sync data in real-time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyTextMuted
                    )
                }
            }

            // --- DATA MANAGEMENT SECTION ---
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = NavyCardSurface,
                border = BorderStroke(1.dp, NavyCardBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "DATA MANAGEMENT",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MintAccent,
                        letterSpacing = 0.6.sp
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = onManualSync,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MintAccent,
                            contentColor = MintOnAccent
                        )
                    ) {
                        Icon(Lucide.RefreshCw, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("SYNC WITH CLOUD NOW", fontWeight = FontWeight.ExtraBold)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Pull the latest changes from Firebase and automatically merge data across all your synced devices.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyTextMuted
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = NavyCardBorder)
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedButton(
                        onClick = { showClearTransactionsDialog = true },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralSoft),
                        border = BorderStroke(1.dp, CoralSoft.copy(alpha = 0.55f))
                    ) {
                        Icon(Lucide.Eraser, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("CLEAR ALL TRANSACTIONS", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "Delete all logged income and expense transactions for every month while keeping your budget categories and income sources intact.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyTextMuted
                    )

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = NavyCardBorder)
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedButton(
                        onClick = { showResetDialog = true },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CoralSoft),
                        border = BorderStroke(1.dp, CoralSoft.copy(alpha = 0.55f))
                    ) {
                        Icon(Lucide.Trash2, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("START FROM SCRATCH", fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    Text(
                        text = "This will permanently delete all budget items, income sources, and transactions for your entire household. This cannot be undone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = NavyTextMuted
                    )
                }
            }
        }
    }

    if (showClearTransactionsDialog) {
        AlertDialog(
            onDismissRequest = { showClearTransactionsDialog = false },
            title = { Text("Clear All Transactions?") },
            text = { Text("Are you sure you want to delete all transactions for every month? Your budget categories, items, and planned income sources will be preserved.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllTransactions()
                        showClearTransactionsDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("YES, CLEAR ALL TRANSACTIONS")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearTransactionsDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Reset All Data?") },
            text = { Text("Are you absolutely sure? This will wipe your entire household budget history and cannot be recovered.") },
            confirmButton = {
                Button(
                    onClick = {
                        onStartFromScratch()
                        showResetDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("YES, WIPE EVERYTHING")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text("CANCEL")
                }
            }
        )
    }
}
