package com.henry.budgetmvp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import androidx.compose.foundation.shape.RoundedCornerShape
import com.henry.budgetmvp.data.HouseholdInvite
import com.henry.budgetmvp.data.UserProfile
import com.henry.budgetmvp.ui.theme.CoralSoft
import com.henry.budgetmvp.ui.theme.MintAccent
import com.henry.budgetmvp.ui.theme.MintOnAccent
import com.henry.budgetmvp.ui.theme.NavyCardBorder
import com.henry.budgetmvp.ui.theme.NavyCardSurface
import com.henry.budgetmvp.ui.theme.NavyHeader
import com.henry.budgetmvp.ui.theme.NavyTextMuted
import com.henry.budgetmvp.ui.theme.NavyTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HouseholdScreen(
    currentUserId: String,
    members: List<UserProfile>,
    pendingInvites: List<HouseholdInvite>,
    onNavigateBack: () -> Unit = {},
    onInviteMember: (String) -> Unit,
    onAcceptInvite: (HouseholdInvite) -> Unit,
    onDeclineInvite: (HouseholdInvite) -> Unit,
    onRefresh: () -> Unit,
    onLeaveHousehold: () -> Unit,
    onResetData: () -> Unit
) {
    var inviteEmail by remember { mutableStateOf("") }
    var showLeaveDialog by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Midnight Navy Top App Bar (Matches Budget, Home, Calendar & Settings)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(NavyHeader)
                .statusBarsPadding()
                .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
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
                        text = "HOUSEHOLD & FAMILY",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = Color.White,
                        letterSpacing = 0.8.sp
                    )
                }

                IconButton(onClick = onRefresh) {
                    Icon(
                        imageVector = Lucide.RefreshCw,
                        contentDescription = "Check for invites",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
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

        // 1. INCOMING INVITES SECTION (Only shows if there are invites)
        if (pendingInvites.isNotEmpty()) {
            Text(
                text = "INCOMING INVITATIONS",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.primary
            )
            pendingInvites.forEach { invite ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = NavyCardSurface,
                    border = BorderStroke(1.dp, MintAccent.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Invite from ${invite.fromEmail}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                text = "Join their shared budget",
                                style = MaterialTheme.typography.labelSmall,
                                color = NavyTextMuted
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(onClick = { onDeclineInvite(invite) }) {
                                Icon(Lucide.X, contentDescription = "Decline", tint = CoralSoft)
                            }
                            IconButton(
                                onClick = { onAcceptInvite(invite) },
                                colors = IconButtonDefaults.iconButtonColors(containerColor = MintAccent)
                            ) {
                                Icon(Lucide.Check, contentDescription = "Accept", tint = MintOnAccent)
                            }
                        }
                    }
                }
            }
        }

        // 2. MEMBERS LIST SECTION
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = NavyCardSurface,
            border = BorderStroke(1.dp, NavyCardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "HOUSEHOLD MEMBERS",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MintAccent,
                    letterSpacing = 0.6.sp
                )
                Spacer(modifier = Modifier.height(12.dp))

                members.forEach { member ->
                    Row(
                        modifier = Modifier.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = MintAccent.copy(alpha = 0.16f),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Lucide.User, contentDescription = null, tint = MintAccent, modifier = Modifier.size(20.dp))
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column {
                            Text(
                                text = if (member.userId == currentUserId) "You" else member.email,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            if (member.userId == member.householdId) {
                                Text("Owner", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MintAccent)
                            }
                        }
                    }
                    if (member != members.last()) {
                        HorizontalDivider(color = NavyCardBorder)
                    }
                }
            }
        }

        // 3. INVITE NEW MEMBER SECTION
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = NavyCardSurface,
            border = BorderStroke(1.dp, NavyCardBorder)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "INVITE A SPOUSE",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MintAccent,
                    letterSpacing = 0.6.sp
                )
                OutlinedTextField(
                    value = inviteEmail,
                    onValueChange = { inviteEmail = it },
                    label = { Text("Spouse's Email") },
                    placeholder = { Text("email@example.com") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    leadingIcon = { Icon(Lucide.Mail, contentDescription = null, tint = MintAccent) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = MintAccent,
                        unfocusedBorderColor = NavyCardBorder,
                        focusedLabelColor = MintAccent,
                        unfocusedLabelColor = NavyTextMuted,
                        cursorColor = MintAccent
                    )
                )
                Button(
                    onClick = {
                        if (inviteEmail.isNotBlank()) {
                            onInviteMember(inviteEmail)
                            inviteEmail = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    enabled = inviteEmail.contains("@"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MintAccent,
                        contentColor = MintOnAccent,
                        disabledContainerColor = NavyTrack,
                        disabledContentColor = NavyTextMuted
                    )
                ) {
                    Icon(Lucide.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("SEND INVITATION", fontWeight = FontWeight.ExtraBold)
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 4. RESET ACTION
        OutlinedButton(
            onClick = { showResetDialog = true },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f))
        ) {
            Text("WIPE ALL BUDGET DATA", fontWeight = FontWeight.Bold)
        }

        OutlinedButton(
            onClick = { showLeaveDialog = true },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Text("RESET TO INDIVIDUAL ACCOUNT", fontWeight = FontWeight.Bold)
        }

        if (showLeaveDialog) {
            AlertDialog(
                onDismissRequest = { showLeaveDialog = false },
                title = { Text("Leave Household") },
                text = { Text("Are you sure you want to leave this shared household? You will return to your own private budget.") },
                confirmButton = {
                    Button(
                        onClick = {
                            onLeaveHousehold()
                            showLeaveDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("LEAVE HOUSEHOLD")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLeaveDialog = false }) {
                        Text("CANCEL")
                    }
                }
            )
        }

        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = { showResetDialog = false },
                title = { Text("Wipe All Budget Data") },
                text = { Text("This will permanently delete all income, categories, and transactions for this household. This action CANNOT be undone. Are you sure?") },
                confirmButton = {
                    Button(
                        onClick = {
                            onResetData()
                            showResetDialog = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("WIPE EVERYTHING")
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
    }
}
