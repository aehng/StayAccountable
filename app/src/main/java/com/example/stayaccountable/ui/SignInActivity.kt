package com.example.stayaccountable.ui

import android.content.Intent
import android.os.Bundle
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
        column.title(R.string.app_name).apply { setPadding(0, dp(48), 0, 0) }
        column.text(getString(R.string.tagline))
        val email = column.field(R.string.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 32)
        val password = column.field(R.string.password, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        lateinit var toggle: com.google.android.material.button.MaterialButton
        val submit = column.button(R.string.sign_in, top = 24) {
            val address = email.text.toString().trim()
            val secret = password.text.toString()
            if (address.isEmpty() || secret.isEmpty()) return@button toast(getString(R.string.enter_both))
            val auth = Firebase.auth
            val task = if (creating) auth.createUserWithEmailAndPassword(address, secret) else auth.signInWithEmailAndPassword(address, secret)
            task.addOnSuccessListener {
                Repo.saveProfile()
                startActivity(Intent(this, MainActivity::class.java))
                finish()
            }.addOnFailureListener(::failed)
        }
        toggle = column.button(R.string.need_account, Kind.QUIET, 4) {
            creating = !creating
            submit.setText(if (creating) R.string.create_account else R.string.sign_in)
            toggle.setText(if (creating) R.string.have_account else R.string.need_account)
        }
    }
}
