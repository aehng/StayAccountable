package com.example.stayaccountable.ui

import android.content.Intent
import android.os.Bundle
import com.example.stayaccountable.BuildConfig
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.monitor.Health
import com.example.stayaccountable.monitor.Tuning
import com.google.android.gms.tasks.Tasks
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.firebase.auth.ktx.auth
import com.google.firebase.firestore.ktx.firestore
import com.google.firebase.ktx.Firebase
import com.stayaccountable.engine.MonitorState
import java.util.concurrent.TimeUnit

class AccountActivity : Screen() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val email = Repo.user?.email ?: return finish()
        val column = column()
        column.title(R.string.account)
        column.text(getString(R.string.signed_in_as, email))
        if (BuildConfig.DEBUG) {
            column.addView(
                MaterialSwitch(this).apply {
                    setText(R.string.tuning_switch)
                    isChecked = Tuning.isOn(context)
                    setOnCheckedChangeListener { _, on -> Tuning.setOn(context, on) }
                },
            )
        }
        column.button(R.string.sign_out, Kind.OUTLINED, 24) {
            confirm(getString(R.string.sign_out_warning), R.string.sign_out) { signOut() }
        }
        column.button(R.string.delete_account, Kind.QUIET, 32) {
            confirm(getString(R.string.delete_warning), R.string.delete_account) {
                Repo.requestAccountDeletion().addOnSuccessListener { leave() }.addOnFailureListener(::failed)
            }
        }
    }

    // The sign-out notice has to reach the server while we are still signed in. If it cannot
    // (offline), the check-ins stop and the server reports the silence instead.
    private fun signOut() {
        Health.report(this, MonitorState.SIGNED_OUT)
        Repo.forgetPush(this)
        val sent = Firebase.firestore.waitForPendingWrites()
        Thread {
            val delivered = runCatching { Tasks.await(sent, 5, TimeUnit.SECONDS) }.isSuccess
            runOnUiThread {
                if (delivered) {
                    leave()
                } else {
                    Repo.registerPush(this)
                    toast(getString(R.string.failed, "no connection, so your partner cannot be told yet"))
                }
            }
        }.start()
    }

    private fun leave() {
        getSharedPreferences("monitor", MODE_PRIVATE).edit().clear().apply()
        Tuning.clear(this)
        Firebase.auth.signOut()
        toSignIn()
    }

    private fun toSignIn() {
        startActivity(Intent(this, SignInActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }
}
