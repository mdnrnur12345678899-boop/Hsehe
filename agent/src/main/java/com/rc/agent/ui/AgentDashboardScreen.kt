package com.rc.agent.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PriceCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rc.agent.data.AgentSession
import com.rc.agent.data.DailyOtpStatsDoc
import com.rc.agent.data.OtpRatesDoc
import com.rc.agent.data.UserBalanceDoc
import com.rc.agent.data.WithdrawRequestDoc
import com.rc.agent.ui.theme.AgentAmber
import com.rc.agent.ui.theme.AgentBgDark
import com.rc.agent.ui.theme.AgentCyan
import com.rc.agent.ui.theme.AgentEmerald
import com.rc.agent.ui.theme.AgentRed
import com.rc.agent.ui.theme.AgentSurfaceDark
import com.rc.agent.ui.theme.AgentSurfaceElevated
import com.rc.agent.ui.theme.AgentTextMuted

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AgentDashboardScreen(
    session: AgentSession,
    todayStats: DailyOtpStatsDoc,
    otpRates: OtpRatesDoc,
    withdrawRequests: List<WithdrawRequestDoc>,
    users: List<UserBalanceDoc>,
    usersError: String?,
    paymentMethods: List<String>,
    minWithdraw: Double,
    isSavingRates: Boolean,
    onSaveRates: (globalRate: Double, rangeRates: Map<String, Double>) -> Unit,
    onSaveMinWithdraw: (Double) -> Unit,
    onUpdateWithdrawStatus: (reqId: String, status: String) -> Unit,
    onAddPaymentMethod: (String) -> Unit,
    onRemovePaymentMethod: (String) -> Unit,
    onRefreshUsers: (showToast: Boolean) -> Unit,
    onRefreshSession: () -> Unit,
    onAdjustUserBalance: (userUid: String, delta: Double) -> Unit,
    onSetUserCustomRate: (userUid: String, rate: Double?) -> Unit,
    onToggleUserBlocked: (userUid: String, blocked: Boolean) -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) }

    LaunchedEffect(selectedTab, session.agentId) {
        if (selectedTab == 3 && session.isPortalActive) {
            onRefreshUsers(false)
        }
    }

    if (!session.isPortalActive) {
        PortalBlockedLockScreen(
            agentName = session.agentName,
            onRefreshStatus = onRefreshSession,
            onLogout = onLogout
        )
        return
    }

    val pendingWithdrawCount = remember(withdrawRequests) {
        withdrawRequests.count { it.isPending }
    }

    Scaffold(
        containerColor = AgentBgDark,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AgentSurfaceDark),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AgentAmber.copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Security,
                                contentDescription = null,
                                tint = AgentAmber,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "RC AJENT",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Ajent: ${session.agentName}",
                                color = AgentTextMuted,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                actions = {
                    Surface(
                        color = (if (session.isActive) AgentEmerald else AgentRed).copy(alpha = 0.16f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, (if (session.isActive) AgentEmerald else AgentRed).copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = if (session.isActive) "ACTIVE" else "BLOCKED",
                            color = if (session.isActive) AgentEmerald else AgentRed,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    IconButton(
                        onClick = onLogout,
                        modifier = Modifier.testTag("agent_logout_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Logout",
                            tint = AgentTextMuted
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = AgentSurfaceDark,
                tonalElevation = 4.dp
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Filled.Analytics, contentDescription = "Overview") },
                    label = { Text("ড্যাশবোর্ড") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF042F2E),
                        selectedTextColor = AgentEmerald,
                        indicatorColor = AgentEmerald,
                        unselectedIconColor = AgentTextMuted,
                        unselectedTextColor = AgentTextMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Filled.PriceCheck, contentDescription = "Rates") },
                    label = { Text("OTP রেট") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF042F2E),
                        selectedTextColor = AgentEmerald,
                        indicatorColor = AgentEmerald,
                        unselectedIconColor = AgentTextMuted,
                        unselectedTextColor = AgentTextMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = {
                        Box {
                            Icon(Icons.Filled.Payments, contentDescription = "Withdrawals")
                            if (pendingWithdrawCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(AgentRed)
                                        .align(Alignment.TopEnd),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = pendingWithdrawCount.toString(),
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    },
                    label = { Text("উইথড্র") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF042F2E),
                        selectedTextColor = AgentEmerald,
                        indicatorColor = AgentEmerald,
                        unselectedIconColor = AgentTextMuted,
                        unselectedTextColor = AgentTextMuted
                    )
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Filled.Group, contentDescription = "Users") },
                    label = { Text("ইউজার") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = Color(0xFF042F2E),
                        selectedTextColor = AgentEmerald,
                        indicatorColor = AgentEmerald,
                        unselectedIconColor = AgentTextMuted,
                        unselectedTextColor = AgentTextMuted
                    )
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (selectedTab) {
                0 -> OverviewTab(session = session, todayStats = todayStats, usersCount = users.size)
                1 -> OtpPricingTab(
                    ratesDoc = otpRates,
                    isSaving = isSavingRates,
                    onSaveRates = { gRate, rRates ->
                        onSaveRates(gRate, rRates)
                    }
                )
                2 -> WithdrawRequestsTab(
                    requests = withdrawRequests,
                    paymentMethods = paymentMethods,
                    minWithdraw = minWithdraw,
                    onSaveMinWithdraw = onSaveMinWithdraw,
                    onAddPaymentMethod = onAddPaymentMethod,
                    onRemovePaymentMethod = onRemovePaymentMethod,
                    onUpdateStatus = onUpdateWithdrawStatus
                )
                3 -> UserBalancesTab(
                    users = users,
                    usersError = usersError,
                    onRefreshUsers = { onRefreshUsers(true) },
                    onAdjustBalance = onAdjustUserBalance,
                    onSetCustomRate = onSetUserCustomRate,
                    onToggleUserBlocked = onToggleUserBlocked
                )
            }
        }
    }
}

@Composable
private fun PortalBlockedLockScreen(
    agentName: String,
    onRefreshStatus: () -> Unit,
    onLogout: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = AgentBgDark
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.5.dp, AgentRed.copy(alpha = 0.6f)),
                colors = CardDefaults.cardColors(containerColor = AgentSurfaceDark)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(AgentRed.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Block,
                            contentDescription = "Blocked",
                            tint = AgentRed,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Text(
                        text = "RC AJENT ব্লক করা হয়েছে",
                        color = Color.White,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "অ্যাডমিন \"$agentName\" এর RC AJENT পোর্টাল অ্যাক্সেস সাময়িকভাবে ব্লক করেছেন। পুনরায় চালু করতে অ্যাডমিনের সাথে যোগাযোগ করুন।",
                        color = AgentTextMuted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = onRefreshStatus,
                        colors = ButtonDefaults.buttonColors(containerColor = AgentEmerald),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("portal_blocked_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = null,
                            tint = Color(0xFF042F2E),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "স্ট্যাটাস চেক করুন",
                            color = Color(0xFF042F2E),
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    OutlinedButton(
                        onClick = onLogout,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF475569)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("portal_blocked_logout_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = AgentTextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "অন্য অ্যাকাউন্টে লগইন / লগআউট",
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OverviewTab(
    session: AgentSession,
    todayStats: DailyOtpStatsDoc,
    usersCount: Int
) {
    val activePanels = remember(session) { session.activePanelsList() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (!session.isActive) {
            Surface(
                color = AgentAmber.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AgentAmber.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = AgentAmber,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "মূল Worker APK (RCcreateFB) বর্তমানে অ্যাডমিন দ্বারা ব্লকড আছে, তবে আপনার RC AJENT পোর্টাল সচল রয়েছে।",
                        color = Color.White,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AgentEmerald.copy(alpha = 0.35f)),
            colors = CardDefaults.cardColors(containerColor = AgentSurfaceDark)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = AgentAmber,
                        modifier = Modifier.size(24.dp)
                    )
                    Column {
                        Text(
                            text = session.agentName,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Agent ID: ${session.agentId} | User: @${session.username}",
                            color = AgentTextMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }

                Surface(
                    color = AgentSurfaceElevated.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "উইথড্র সিস্টেম:",
                                color = AgentTextMuted,
                                fontSize = 12.sp
                            )
                            Text(
                                text = if (session.withdrawEnabled) "সক্রিয় (Active)" else "নিষ্ক্রিয় (Disabled)",
                                color = if (session.withdrawEnabled) AgentEmerald else AgentRed,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "নিবন্ধিত মোট ইউজার:",
                                color = AgentTextMuted,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "$usersCount জন",
                                color = AgentCyan,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, AgentCyan.copy(alpha = 0.35f)),
            colors = CardDefaults.cardColors(containerColor = AgentSurfaceDark)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Analytics,
                        contentDescription = null,
                        tint = AgentCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "আজকের ওটিপি স্ট্যাটাস (Today's Live OTP)",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "তারিখ: ${todayStats.dateKey.ifBlank { "আজ" }}",
                    color = AgentTextMuted,
                    fontSize = 11.5.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OtpPanelCountTile(
                        modifier = Modifier.weight(1f),
                        panelName = "STEX",
                        count = todayStats.stexCount,
                        accent = AgentEmerald
                    )
                    OtpPanelCountTile(
                        modifier = Modifier.weight(1f),
                        panelName = "MK Net",
                        count = todayStats.mkCount,
                        accent = AgentCyan
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OtpPanelCountTile(
                        modifier = Modifier.weight(1f),
                        panelName = "SL Virt",
                        count = todayStats.slCount,
                        accent = AgentAmber
                    )
                    OtpPanelCountTile(
                        modifier = Modifier.weight(1f),
                        panelName = "Arzen",
                        count = todayStats.arzenCount,
                        accent = Color(0xFFA855F7)
                    )
                }

                Surface(
                    color = AgentEmerald.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AgentEmerald.copy(alpha = 0.4f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "আজকের মোট OTP:",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "${todayStats.totalCount} টি",
                            color = AgentEmerald,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, Color(0xFF1E293B)),
            colors = CardDefaults.cardColors(containerColor = AgentSurfaceDark)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = AgentAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "প্যানেল API স্ট্যাটাস (প্যানেল সেটিংস)",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Text(
                    text = "🔒 সিকিউরিটি পলিসি অনুযায়ী API কী শুধুমাত্র অ্যাডমিন দ্বারা নিয়ন্ত্রিত। আপনি এখান থেকে সক্রিয় প্যানেল দেখতে পারেন।",
                    color = AgentTextMuted,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("STEX", "MK Network", "SL Virtual", "ArzenSms").forEach { panelName ->
                        val isConfigured = activePanels.any { it.equals(panelName, ignoreCase = true) }
                        Surface(
                            color = if (isConfigured) AgentEmerald.copy(alpha = 0.15f) else AgentSurfaceElevated.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (isConfigured) AgentEmerald.copy(alpha = 0.4f) else Color(0xFF334155))
                        ) {
                            Text(
                                text = (if (isConfigured) "✅ $panelName" else "⚪ $panelName"),
                                color = if (isConfigured) AgentEmerald else AgentTextMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OtpPanelCountTile(
    modifier: Modifier = Modifier,
    panelName: String,
    count: Long,
    accent: Color
) {
    Surface(
        modifier = modifier,
        color = AgentSurfaceDark,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = count.toString(),
                color = accent,
                fontSize = 20.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Text(
                text = panelName,
                color = AgentTextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
