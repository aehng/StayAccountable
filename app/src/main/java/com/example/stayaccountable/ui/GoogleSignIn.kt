package com.example.stayaccountable.ui

import android.app.Activity
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CredentialManagerCallback
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetCredentialResponse
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.example.stayaccountable.R
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Shows the phone's Google account picker. */
object GoogleSignIn {
    /** [onAccount] gets the email and the token Firebase signs in with. Closing the picker calls nothing. */
    fun pick(activity: Activity, onAccount: (email: String, idToken: String) -> Unit, onError: (Exception) -> Unit) {
        val option = GetSignInWithGoogleOption.Builder(activity.getString(R.string.default_web_client_id)).build()
        CredentialManager.create(activity).getCredentialAsync(
            activity,
            GetCredentialRequest.Builder().addCredentialOption(option).build(),
            CancellationSignal(),
            ContextCompat.getMainExecutor(activity),
            object : CredentialManagerCallback<GetCredentialResponse, GetCredentialException> {
                override fun onResult(result: GetCredentialResponse) = read(result.credential, onAccount, onError)

                override fun onError(e: GetCredentialException) {
                    if (e !is GetCredentialCancellationException) onError(e)
                }
            },
        )
    }

    private fun read(credential: Credential, onAccount: (String, String) -> Unit, onError: (Exception) -> Unit) {
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            return onError(IllegalStateException("Google did not return an account"))
        }
        try {
            val google = GoogleIdTokenCredential.createFrom(credential.data)
            onAccount(google.id, google.idToken)
        } catch (e: Exception) {
            onError(e)
        }
    }
}
