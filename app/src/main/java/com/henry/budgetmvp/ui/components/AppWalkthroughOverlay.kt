package com.henry.budgetmvp.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.henry.budgetmvp.ui.navigation.Screen
import com.henry.budgetmvp.ui.theme.*

data class AppTourStop(
    val stepIndex: Int,
    val targetScreen: Screen,
    val navSlotIndex: Int, // 0=Home, 1=Budget, 2=Center FAB (+), 3=Calendar, 4=Transactions
    val badge: String,
    val title: String,
    val description: String,
    val proTip: String,
    val icon: ImageVector
)

val LIVE_APP_TOUR_STOPS: List<AppTourStop> = listOf(
    AppTourStop(
        stepIndex = 0,
        targetScreen = Screen.BUDGET,
        navSlotIndex = 1,
        badge = "STEP 1 OF 5 • BUDGET",
        title = "Your Monthly Budget Plan",
        description = "The top card shows your monthly income and Ready to Assign balance. Give every dollar a job across your categories until Ready to Assign reaches \$0. Tap any item to edit its plan, rollover savings, or bill schedule.",
        proTip = "Tap the top card anytime to view or add paychecks.",
        icon = Lucide.CircleDollarSign
    ),
    AppTourStop(
        stepIndex = 1,
        targetScreen = Screen.BUDGET,
        navSlotIndex = 2,
        badge = "STEP 2 OF 5 • QUICK ADD (+)",
        title = "Log Spending in Seconds",
        description = "The center + button is always one tap away. Use it to log an expense, record an irregular or contractor paycheck, scan a receipt, or create a brand-new budget envelope right from the form.",
        proTip = "Turn on Auto-Capture Bank Alerts in Settings to log purchases automatically.",
        icon = Lucide.Plus
    ),
    AppTourStop(
        stepIndex = 2,
        targetScreen = Screen.CALENDAR,
        navSlotIndex = 3,
        badge = "STEP 3 OF 5 • CALENDAR",
        title = "Bill Calendar & Paycheck Planner",
        description = "See every recurring bill and payday on one calendar. Switch to Paycheck Planner to see which bills are funded by each paycheck — anchored to your real checking balance so you catch cash-flow crunches early.",
        proTip = "Use Scan Bills anytime to detect new subscriptions without importing old transactions.",
        icon = Lucide.Calendar
    ),
    AppTourStop(
        stepIndex = 3,
        targetScreen = Screen.TRANSACTIONS,
        navSlotIndex = 4,
        badge = "STEP 4 OF 5 • TRANSACTIONS",
        title = "Activity, CSV Import & Reconcile",
        description = "Every expense and paycheck lives here. Import your bank's latest CSV or PDF statement to auto-categorize activity, then tap Reconcile to lock in your real bank balance and keep your app 100% accurate.",
        proTip = "Once you categorize a merchant, the app remembers it automatically next month.",
        icon = Lucide.ArrowLeftRight
    ),
    AppTourStop(
        stepIndex = 4,
        targetScreen = Screen.HOME,
        navSlotIndex = 0,
        badge = "STEP 5 OF 5 • HOME",
        title = "Your Daily Financial Check-In",
        description = "Home gives you an at-a-glance snapshot of your month: your weekly logging streak, safe daily spending pace, and upcoming bills due in the next 14 days so nothing ever sneaks up on you.",
        proTip = "You can replay this tour or re-run Guided Setup anytime from the top-right menu.",
        icon = Lucide.House
    )
)

/**
 * Live floating tour card anchored just above the bottom navigation bar so the user
 * can see the actual active screen update live behind/above the guide as they step through.
 */
@Composable
fun AppWalkthroughOverlay(
    currentStepIndex: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val safeIndex = currentStepIndex.coerceIn(0, LIVE_APP_TOUR_STOPS.lastIndex)
    val stop = LIVE_APP_TOUR_STOPS[safeIndex]
    val isFirst = safeIndex == 0
    val isLast = safeIndex == LIVE_APP_TOUR_STOPS.lastIndex

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 14.dp, end = 14.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = NavyCardSurface,
                shadowElevation = 18.dp,
                border = BorderStroke(1.5.dp, MintAccent.copy(alpha = 0.7f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(NavyCardGlow.copy(alpha = 0.45f), NavyCardSurface)
                            )
                        )
                        .padding(18.dp)
                ) {
                    AnimatedContent(
                        targetState = stop,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "tour_stop_content"
                    ) { activeStop ->
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Header row: Badge + Skip
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Surface(
                                        color = MintAccent.copy(alpha = 0.18f),
                                        shape = CircleShape,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = activeStop.icon,
                                                contentDescription = null,
                                                tint = MintAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = activeStop.badge,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MintAccent,
                                        letterSpacing = 0.7.sp
                                    )
                                }

                                TextButton(
                                    onClick = onFinish,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "Skip Tour",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = NavyTextMuted,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Text(
                                text = activeStop.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )

                            Text(
                                text = activeStop.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.88f),
                                lineHeight = 19.sp
                            )

                            // Compact Pro-Tip strip
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = NavyTrack.copy(alpha = 0.75f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Lucide.Lightbulb,
                                        contentDescription = null,
                                        tint = MintAccent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = activeStop.proTip,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NavyTextMuted,
                                        lineHeight = 15.sp
                                    )
                                }
                            }

                            // Progress dots + Back / Next controls
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    LIVE_APP_TOUR_STOPS.forEachIndexed { idx, _ ->
                                        Box(
                                            modifier = Modifier
                                                .height(6.dp)
                                                .width(if (idx == safeIndex) 18.dp else 6.dp)
                                                .clip(CircleShape)
                                                .background(if (idx == safeIndex) MintAccent else NavyTrack)
                                        )
                                    }
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!isFirst) {
                                        OutlinedButton(
                                            onClick = onPrevious,
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, NavyCardBorder),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                        ) {
                                            Text("Back", color = Color.White, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                    Button(
                                        onClick = if (isLast) onFinish else onNext,
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MintAccent,
                                            contentColor = MintOnAccent
                                        ),
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = if (isLast) "Start Budgeting!" else "Next",
                                            fontWeight = FontWeight.ExtraBold
                                        )
                                        if (!isLast) {
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Icon(Lucide.ArrowRight, null, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom visual pointer row aligned with the 5 bottom-nav slots (Home | Budget | + | Calendar | Transactions)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (slot in 0..4) {
                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        if (slot == stop.navSlotIndex) {
                            Surface(
                                color = MintAccent,
                                shape = CircleShape,
                                shadowElevation = 6.dp
                            ) {
                                Icon(
                                    imageVector = Lucide.ChevronDown,
                                    contentDescription = null,
                                    tint = MintOnAccent,
                                    modifier = Modifier
                                        .padding(4.dp)
                                        .size(16.dp)
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}
