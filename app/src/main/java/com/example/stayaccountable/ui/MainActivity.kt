package com.example.stayaccountable.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.monitor.Health
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.stayaccountable.engine.MonitorState

/** Home: whether monitoring works, what still needs setting up, and the recent record. */
class MainActivity : Screen() {
    private var hasPartner = true

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            else render()
        }

    private lateinit var status: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Repo.uid == null) {
            startActivity(Intent(this, SignInActivity::class.java))
            finish()
        }
    }

    override fun onStart() {
        super.onStart()
        val uid = Repo.uid ?: return
        val column = column()
        column.title(R.string.app_name)
        status = column.group()
        column.button(R.string.partner, Kind.OUTLINED) { startActivity(Intent(this, PartnerActivity::class.java)) }
        column.button(R.string.account, Kind.QUIET, 0) { startActivity(Intent(this, AccountActivity::class.java)) }
        column.section(R.string.recent_activity)
        val activity = column.group()
        listen(Repo.watchEvents(uid) { activity.showEvents(it) })
        listen(Repo.watchPartners { hasPartner = it.isNotEmpty(); render() })
        render()
    }

    override fun onResume() {
        super.onResume()
        if (Repo.uid == null) return
        Health.report(this)
        Repo.registerPush(this)
        render()
    }

    private fun render() {
        if (!::status.isInitialized) return
        status.removeAllViews()
        val state = Health.current(this)
        val (titleId, detailId, color) = when (state) {
            MonitorState.OK -> Triple(R.string.state_on, if (hasPartner) R.string.state_on_detail else R.string.state_on_no_partner, R.color.ok)
            MonitorState.PAUSED -> Triple(R.string.state_paused, R.string.state_paused_detail, R.color.warn)
            MonitorState.ACCESS_LOST -> Triple(R.string.state_off, R.string.state_off_detail, R.color.bad)
            MonitorState.SERVICE_STOPPED -> Triple(R.string.state_stopped, R.string.state_stopped_detail, R.color.bad)
            MonitorState.NOTIFICATIONS_OFF -> Triple(R.string.state_notifications, R.string.state_on_detail, R.color.warn)
            MonitorState.SIGNED_OUT -> Triple(R.string.state_off, R.string.state_off_detail, R.color.bad)
        }
        val card = status.card(16, color)
        card.text(getString(titleId), com.google.android.material.R.style.TextAppearance_Material3_TitleLarge, 0, color)
        card.text(getString(detailId))

        if (!Health.hasAccess(this)) card.button(R.string.fix_access) { askForAccess() }
        if (state == MonitorState.SERVICE_STOPPED) card.button(R.string.fix_access) { openAccessSettings() }
        if (!Health.notificationsOn(this)) card.button(R.string.fix_notifications, Kind.OUTLINED) { askForNotifications() }
        if (!Health.batteryUnrestricted(this)) card.button(R.string.fix_battery, Kind.OUTLINED) { askToSkipBatteryLimits() }
        if (!hasPartner) card.button(R.string.fix_partner, Kind.OUTLINED) { startActivity(Intent(this, PartnerActivity::class.java)) }

        if (Health.hasAccess(this)) {
            if (Health.isPaused(this)) {
                card.button(R.string.resume) { Health.setPaused(this, false); render() }
            } else {
                card.button(R.string.pause, Kind.QUIET) {
                    confirm(getString(R.string.pause_warning), R.string.pause) { Health.setPaused(this, true); render() }
                }
            }
        }
    }

    private fun askForAccess() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.disclosure_title)
            .setMessage(R.string.disclosure)
            .setPositiveButton(R.string.agree) { _, _ -> openAccessSettings() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun openAccessSettings() = startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        }
    }

    // Allowed here because staying awake is the app's whole job.
    @SuppressLint("BatteryLife")
    private fun askToSkipBatteryLimits() {
        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }
}
