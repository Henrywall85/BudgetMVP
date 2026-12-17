package com.henry.budgetmvp.ui.components

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.ui.theme.*
import kotlinx.coroutines.launch

object ReconcileTutorialPrefs {
    private const val PREFS_NAME = "budget_prefs"
    private const val KEY_SEEN = "reconcile_tutorial_seen"

    fun hasSeen(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_SEEN, false)
    }

    fun markSeen(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SEEN, true)
            .apply()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReconcileTutorialSheet(
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pagerState = rememberPagerState(pageCount = { 4 })
    val scope = rememberCoroutineScope()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        properties = budgetModalBottomSheetProperties()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top bar: Title + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Lucide.Lightbulb,
                        contentDescription = null,
                        tint = BrandEmerald,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "How Reconciliation Works",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "Skip",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 4-Slide Horizontal Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth()
            ) { page ->
                when (page) {
                    0 -> SlideSavePointAnalogy()
                    1 -> SlideTransactionStates()
                    2 -> SlideSimpleRoutine()
                    else -> SlideHandlingMismatches()
                }
            }

            // Progress Dots
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(4) { idx ->
                    val active = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .height(7.dp)
                            .width(if (active) 22.dp else 7.dp)
                            .clip(CircleShape)
                            .background(
                                if (active) BrandEmerald else MaterialTheme.colorScheme.outlineVariant
                            )
                    )
                }
            }

            // Navigation Buttons (Back / Next or Done)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (pagerState.currentPage > 0) {
                    OutlinedButton(
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                        },
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Lucide.ArrowLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Back", fontWeight = FontWeight.SemiBold)
                    }
                }

                Button(
                    onClick = {
                        if (pagerState.currentPage < 3) {
                            scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                        } else {
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent
                    )
                ) {
                    Text(
                        text = if (pagerState.currentPage < 3) "Next" else "Got It — Let's Start",
                        fontWeight = FontWeight.ExtraBold
                    )
                    if (pagerState.currentPage < 3) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(Lucide.ArrowRight, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TutorialVisualCard(
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                brush = Brush.radialGradient(
                    colors = listOf(NavyCardGlow, NavyCardSurface),
                    center = Offset(420f, 120f),
                    radius = 560f
                )
            )
            .border(1.dp, NavyCardBorder, RoundedCornerShape(18.dp))
            .padding(16.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
private fun SlideSavePointAnalogy() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TutorialVisualCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.Start) {
                    Text(
                        text = "YOUR BANK APP",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = NavyTextMuted
                    )
                    Text(
                        text = "$1,450.00",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(MintAccent.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Lucide.ArrowLeftRight,
                        contentDescription = null,
                        tint = MintAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "BUDGETQUEST",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = NavyTextMuted
                    )
                    Text(
                        text = "$1,450.00",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MintAccent
                    )
                }
            }

            Surface(
                color = MintAccent.copy(alpha = 0.15f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Lucide.Lock, contentDescription = null, tint = MintAccent, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Save Point Locked — In Sync!",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MintAccent
                    )
                }
            }
        }

        Text(
            text = "1. A Weekly \"Save Point\" for Your Money",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Your Budget tab is your plan. Reconcile is a quick 60-second reality check comparing BudgetQuest to your real banking app so missed receipts or forgotten autopays never throw your numbers off.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SlideTransactionStates() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TutorialVisualCard {
            StateExampleRow(
                badgeBg = Color.Transparent,
                badgeBorder = NavyTextMuted,
                icon = null,
                iconTint = Color.White,
                title = "Pending (Uncleared)",
                subtitle = "Logged by you, still processing at the bank",
                amount = "-$12.50"
            )
            HorizontalDivider(color = NavyCardBorder)
            StateExampleRow(
                badgeBg = MintAccent,
                badgeBorder = null,
                icon = Lucide.Check,
                iconTint = MintOnAccent,
                title = "Cleared",
                subtitle = "Posted in your bank (PDF/CSV rows start here)",
                amount = "-$84.20"
            )
            HorizontalDivider(color = NavyCardBorder)
            StateExampleRow(
                badgeBg = BrandEmerald.copy(alpha = 0.22f),
                badgeBorder = null,
                icon = Lucide.Lock,
                iconTint = MintAccent,
                title = "Locked (Reconciled)",
                subtitle = "Already verified — hidden so your list stays clean",
                amount = "-$142.30"
            )
        }

        Text(
            text = "2. Pending vs. Cleared vs. Locked",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Tap any transaction's circle to check it off as Cleared once it shows as posted in your banking app. When you reconcile, all Cleared rows become Locked (🔒) so you never have to re-check them.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StateExampleRow(
    badgeBg: Color,
    badgeBorder: Color?,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    iconTint: Color,
    title: String,
    subtitle: String,
    amount: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(badgeBg)
                .then(
                    if (badgeBorder != null) Modifier.border(1.5.dp, badgeBorder, CircleShape) else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(13.dp))
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = NavyTextMuted)
        }
        Text(text = amount, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
    }
}

@Composable
private fun SlideSimpleRoutine() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TutorialVisualCard {
            RoutineStepRow("1", "Set Starting Balance (first time only)", "Tell BudgetQuest what's in checking today.")
            RoutineStepRow("2", "Import Bank PDF or Log Spending", "Auto-matches existing entries & learns Payee Rules.")
            RoutineStepRow("3", "Approve & Tap \"Reconcile Now\"", "Confirm your posted bank balance matches & lock.")
        }

        Text(
            text = "3. Your Simple 3-Step Routine",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Imported PDF/CSV rows land in \"To Approve\" so you can double-check categories first. Then tap Reconcile Now — BudgetQuest asks a single Yes/No question to confirm your posted bank balance.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RoutineStepRow(stepNum: String, title: String, detail: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .background(MintAccent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stepNum,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MintOnAccent
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text(text = detail, style = MaterialTheme.typography.labelSmall, color = NavyTextMuted)
        }
    }
}

@Composable
private fun SlideHandlingMismatches() {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TutorialVisualCard {
            OutcomeRow(
                icon = Lucide.CircleCheck,
                tint = MintAccent,
                title = "Exact Match ($0.00 off)",
                detail = "Tap \"Yes, It Matches!\" and lock your save point."
            )
            HorizontalDivider(color = NavyCardBorder)
            OutcomeRow(
                icon = Lucide.Clock,
                tint = Color(0xFF38BDF8),
                title = "Off by Pending Items",
                detail = "BudgetQuest detects it automatically — you can still lock Cleared items now."
            )
            HorizontalDivider(color = NavyCardBorder)
            OutcomeRow(
                icon = Lucide.Scale,
                tint = StatusAmber,
                title = "Missing Receipt or Small Gap",
                detail = "Tap \"Check Transactions\" to hunt it down, or \"Create Adjustment\" to sync and move on."
            )
        }

        Text(
            text = "4. What If the Numbers Don't Match?",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Don't stress if you're off by a few dollars! BudgetQuest tells you whether the gap is just pending charges, lets you track down missing receipts live, or creates a one-tap adjustment so you can keep moving.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Start
        )
    }
}

@Composable
private fun OutcomeRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    title: String,
    detail: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp).padding(top = 2.dp))
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text(text = detail, style = MaterialTheme.typography.labelSmall, color = NavyTextMuted)
        }
    }
}
