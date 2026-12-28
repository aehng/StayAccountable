package com.example.stayaccountable.ui

import android.content.Intent
import android.os.Bundle
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo
import com.example.stayaccountable.monitor.Health
import com.example.stayaccountable.monitor.Tuning
import com.google.android.gms.tasks.Tasks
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
        val watchOnly = Health.watchOnly(this)
        column.button(if (watchOnly) R.string.watch_only_off else R.string.watch_only_choose, Kind.OUTLINED, 24) {
            if (watchOnly) {
                Health.setWatchOnly(this, false)
                Health.report(this)
                recreate()
            } else {
                confirm(getString(R.string.watch_only_confirm), R.string.watch_only_agree) { Health.setWatchOnly(this, true); recreate() }
            }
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
