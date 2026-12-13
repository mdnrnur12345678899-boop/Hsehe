package com.rc.agent.data

import android.content.Context
import android.content.SharedPreferences

class AgentAuthManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("rc_agent_auth_prefs", Context.MODE_PRIVATE)

    fun getStoredSession(): AgentSession? {
        val agentId = prefs.getString("agent_id", null) ?: return null
        return AgentSession(
            agentId = agentId,
            agentName = prefs.getString("agent_name", "") ?: "",
            username = prefs.getString("username", "") ?: "",
            adminUid = prefs.getString("admin_uid", "") ?: "",
            status = prefs.getString("status", "ACTIVE") ?: "ACTIVE",
            portalStatus = prefs.getString("portal_status", "ACTIVE") ?: "ACTIVE",
            withdrawEnabled = prefs.getBoolean("withdraw_enabled", true),
            minWithdraw = prefs.getFloat("min_withdraw", 50.0f).toDouble(),
            stexActive = prefs.getBoolean("stex_active", false),
            mkActive = prefs.getBoolean("mk_active", false),
            slActive = prefs.getBoolean("sl_active", false),
            arzenActive = prefs.getBoolean("arzen_active", false),
            channelUrl = prefs.getString("channel_url", "") ?: ""
        )
    }

    fun saveSession(session: AgentSession) {
        prefs.edit()
            .putString("agent_id", session.agentId)
            .putString("agent_name", session.agentName)
            .putString("username", session.username)
            .putString("admin_uid", session.adminUid)
            .putString("status", session.status)
            .putString("portal_status", session.portalStatus)
            .putBoolean("withdraw_enabled", session.withdrawEnabled)
            .putFloat("min_withdraw", session.minWithdraw.toFloat())
            .putBoolean("stex_active", session.stexActive)
            .putBoolean("mk_active", session.mkActive)
            .putBoolean("sl_active", session.slActive)
            .putBoolean("arzen_active", session.arzenActive)
            .putString("channel_url", session.channelUrl)
            .apply()
    }

    fun clearSession() {
        prefs.edit().clear().apply()
    }
}
