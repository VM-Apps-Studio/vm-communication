package com.vmapps.communication.ui.screens
import androidx.compose.ui.platform.LocalContext
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import androidx.credentials.GetCredentialRequest
import androidx.credentials.CredentialManager
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(
    authRepo: AuthRepository,
    onSuccess: () -> Unit,
    onPreviewUi: () -> Unit
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(id = R.drawable.brand_logo),
            contentDescription = stringResource(R.string.app_name),
            modifier = Modifier.size(88.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.tagline), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = email,
            onValueChange = { email = it },
            label = { Text(stringResource(R.string.email)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text(stringResource(R.string.password)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth()
        )
        if (errorMsg != null) {
            Spacer(Modifier.height(8.dp))
            Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.height(20.dp))

        Button(
            onClick = {
                loading = true
                errorMsg = null
                scope.launch {
                    authRepo.signInEmail(email, password)
                        .onSuccess { onSuccess() }
                        .onFailure { errorMsg = it.localizedMessage }
                    loading = false
                }
            },
            enabled = !loading && email.isNotBlank() && password.length >= 6,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(stringResource(R.string.sign_in))
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                loading = true
                errorMsg = null
                scope.launch {
                    authRepo.signUpEmail(email, password)
                        .onSuccess { onSuccess() }
                        .onFailure { errorMsg = it.localizedMessage }
                    loading = false
                }
            },
            enabled = !loading && email.isNotBlank() && password.length >= 6,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(stringResource(R.string.create_account))
        }
        Spacer(Modifier.height(16.dp))

    OutlinedButton(
        onClick = {
            val act = context.findActivity()
            if (act == null) {
                errorMsg = "Activity unavailable"
            } else {
                scope.launch {
                    loading = true
                    errorMsg = null
                    val res = launchGoogleSignIn(act, authRepo, "YOUR_WEB_CLIENT_ID")
                    loading = false
                    res.onSuccess { onSuccess() }.onFailure { errorMsg = it.message ?: "Google sign-in failed" }
                }
            }
        },
        enabled = !loading,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Continue with Google")
    }

        TextButton(onClick = onPreviewUi) {
            Text(stringResource(R.string.preview_ui_btn))
        }
    }
}



private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

suspend fun launchGoogleSignIn(
    activity: Activity,
    authRepo: com.vmapps.communication.auth.AuthRepository,
    webClientId: String,
): Result<Unit> = runCatching {
    val cm = CredentialManager.create(activity)
    val option = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(false)
        .setServerClientId(webClientId)
        .build()
    val req = GetCredentialRequest.Builder()
        .addCredentialOption(option)
        .build()
    val resp = cm.getCredential(activity, req)
    val googleCred = GoogleIdTokenCredential.createFrom(resp.credential.data)
    authRepo.signInWithGoogle(googleCred.idToken).getOrThrow()
}
