package com.example.stayaccountable.ui

import android.content.Intent
import android.os.Bundle
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.AuthCredential
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import androidx.annotation.StringRes
import android.widget.EditText
import android.text.InputType
import com.example.stayaccountable.R
import com.example.stayaccountable.data.Repo
import com.google.firebase.auth.ktx.auth
import com.google.firebase.ktx.Firebase

class SignInActivity : Screen() {
    private var creating = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = column()
        column.title(getString(R.string.app_name), top = 48)
        column.muted(getString(R.string.tagline))
        val email = column.field(getString(R.string.email), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 32)
        val password = column.field(getString(R.string.password), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        lateinit var toggle: com.google.android.material.button.MaterialButton
        val submit = column.button(getString(R.string.sign_in), top = 24) {
            val address = email.text.toString().trim()
            val secret = password.text.toString()
            if (address.isEmpty() || secret.isEmpty()) return@button toast(getString(R.string.enter_both))
            val auth = Firebase.auth
            val task = if (creating) auth.createUserWithEmailAndPassword(address, secret) else auth.signInWithEmailAndPassword(address, secret)
            task.addOnSuccessListener { finishSignIn() }.addOnFailureListener {
                when {
                    it is FirebaseAuthUserCollisionException -> toast(getString(R.string.email_taken))
                    it is FirebaseAuthInvalidCredentialsException && !creating -> toast(getString(R.string.wrong_password))
                    else -> failed(it)
                }
            }
        }
        column.button(getString(R.string.google_sign_in), Kind.OUTLINED, 8) { GoogleSignIn.pick(this, ::signInWithGoogle, ::failed) }
        toggle = column.button(getString(R.string.need_account), Kind.QUIET, 4) {
            creating = !creating
            submit.setText(if (creating) R.string.create_account else R.string.sign_in)
            toggle.setText(if (creating) R.string.have_account else R.string.need_account)
        }
    }

    private fun signInWithGoogle(email: String, idToken: String) {
        val google = GoogleAuthProvider.getCredential(idToken, null)
        Firebase.auth.signInWithCredential(google).addOnSuccessListener {
            Repo.passwordWasDropped { dropped -> if (dropped) offerPassword(email) else finishSignIn() }
        }.addOnFailureListener {
            // Firebase would not join them by itself, so the password proves the account is theirs.
            if (it is FirebaseAuthUserCollisionException) mergeInto(email, google) else failed(it)
        }
    }

    private fun mergeInto(email: String, google: AuthCredential): Unit = askPassword(
        getString(R.string.merge_title), getString(R.string.merge_body, email), R.string.merge, R.string.cancel, onCancel = {},
    ) { password ->
        Firebase.auth.signInWithEmailAndPassword(email, password)
            .onSuccessTask { it.user!!.linkWithCredential(google) }
            .addOnSuccessListener { finishSignIn() }
            .addOnFailureListener(::failed)
    }

    /** The Google account is now the account. A password can be added back to it, never the reverse. */
    private fun offerPassword(email: String): Unit = askPassword(
        getString(R.string.merged_title), getString(R.string.merged_body, email), R.string.keep_password, R.string.google_only,
        onCancel = { Repo.forgetPassword(); finishSignIn() },
    ) { password ->
        Firebase.auth.currentUser?.linkWithCredential(EmailAuthProvider.getCredential(email, password))
            ?.addOnSuccessListener { finishSignIn() }
            ?.addOnFailureListener { failed(it); offerPassword(email) }
    }

    private fun askPassword(
        title: String, message: String, @StringRes yes: Int, @StringRes no: Int, onCancel: () -> Unit, onPassword: (String) -> Unit,
    ) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setHint(R.string.password)
        }
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(message).setView(input).setCancelable(false)
            .setPositiveButton(yes) { _, _ ->
                val password = input.text.toString()
                if (password.length >= 6) onPassword(password) else askPassword(title, message, yes, no, onCancel, onPassword)
            }
            .setNegativeButton(no) { _, _ -> onCancel() }
            .show()
    }

    private fun finishSignIn() {
        Repo.saveProfile()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
