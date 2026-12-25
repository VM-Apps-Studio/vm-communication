package com.vmapps.communication.ui.screens

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.ui.components.SoftTextField
import com.vmapps.communication.ui.components.TonalIconBadge
import kotlinx.coroutines.launch

private const val GOOGLE_WEB_CLIENT_ID =
    "32459023791-76cfmicloivf3ed8vag2oomlq6uveuf3.apps.googleusercontent.com"

@Composable
fun LoginScreen(
    activity: ComponentActivity,
    authRepo: AuthRepository,
    initialEmail: String = "",
    infoBanner: String? = null,
    onSignedIn: (needsHandle: Boolean) -> Unit,
    onOpenSignUp: () -> Unit
) {
    var email by remember(initialEmail) { mutableStateOf(initialEmail) }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var bannerMsg by remember(infoBanner) { mutableStateOf(infoBanner) }
    var showResetDialog by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val enterValidEmail = stringResource(R.string.enter_valid_email)
    val passwordMinLen = stringResource(R.string.password_min_len)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(92.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.brand_logo),
                    contentDescription = stringResource(R.string.app_name),
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(18.dp))
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(26.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!bannerMsg.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = bannerMsg!!,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                    }

                    SoftTextField(
                        value = email,
                        onValueChange = { email = it },
                        placeholder = stringResource(R.string.email),
                        leadingIcon = Icons.Default.Email,
                        keyboardType = KeyboardType.Email,
                        showClear = true
                    )
                    SoftTextField(
                        value = password,
                        onValueChange = { password = it },
                        placeholder = stringResource(R.string.password),
                        leadingIcon = Icons.Default.Lock,
                        isPassword = true,
                        keyboardType = KeyboardType.Password
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { showResetDialog = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.forgot_password),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    if (errorMsg != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = errorMsg!!,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            val trimmedEmail = email.trim()
                            if (trimmedEmail.isBlank() || !trimmedEmail.contains("@")) {
                                errorMsg = enterValidEmail
                                return@Button
                            }
                            if (password.length < 6) {
                                errorMsg = passwordMinLen
                                return@Button
                            }
                            loading = true
                            errorMsg = null
                            bannerMsg = null
                            scope.launch {
                                authRepo.signInEmail(trimmedEmail, password)
                                    .onSuccess {
                                        val profile = authRepo.fetchMyProfile().getOrNull()
                                        onSignedIn(profile == null || profile.handle.isBlank())
                                    }
                                    .onFailure { errorMsg = it.localizedMessage ?: "Sign in failed" }
                                loading = false
                            }
                        },
                        enabled = !loading,
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        if (loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(
                                stringResource(R.string.sign_in),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.or_divider),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.outlineVariant)
            }

            Spacer(Modifier.height(16.dp))

            FilledTonalButton(
                onClick = {
                    scope.launch {
                        loading = true
                        errorMsg = null
                        bannerMsg = null
                        launchGoogleSignIn(activity, authRepo, GOOGLE_WEB_CLIENT_ID)
                            .onSuccess {
                                val profile = authRepo.fetchMyProfile().getOrNull()
                                onSignedIn(profile == null || profile.handle.isBlank())
                            }
                            .onFailure { errorMsg = it.localizedMessage ?: "Google sign-in failed" }
                        loading = false
                    }
                },
                enabled = !loading,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AccountCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.continue_with_google),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = stringResource(R.string.new_here_prefix),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = onOpenSignUp,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = stringResource(R.string.create_account),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }

    if (showResetDialog) {
        var resetEmail by remember { mutableStateOf(email.trim()) }
        var resetLoading by remember { mutableStateOf(false) }
        var resetStatus by remember { mutableStateOf<String?>(null) }
        var resetError by remember { mutableStateOf<String?>(null) }
        val sentMsg = stringResource(R.string.reset_link_sent)

        AlertDialog(
            onDismissRequest = { if (!resetLoading) showResetDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(24.dp),
            icon = { TonalIconBadge(icon = Icons.Default.LockReset, sizeDp = 42) },
            title = { Text(stringResource(R.string.reset_password_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.reset_password_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SoftTextField(
                        value = resetEmail,
                        onValueChange = { resetEmail = it },
                        placeholder = stringResource(R.string.email),
                        leadingIcon = Icons.Default.Email,
                        keyboardType = KeyboardType.Email,
                        showClear = true
                    )
                    if (resetStatus != null) {
                        Text(
                            text = resetStatus!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (resetError != null) {
                        Text(
                            text = resetError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetDialog = false },
                    enabled = !resetLoading
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = resetEmail.trim()
                        if (clean.isBlank() || !clean.contains("@")) {
                            resetError = enterValidEmail
                            return@Button
                        }
                        resetLoading = true
                        resetError = null
                        resetStatus = null
                        scope.launch {
                            authRepo.sendPasswordReset(clean)
                                .onSuccess { resetStatus = sentMsg }
                                .onFailure { resetError = it.localizedMessage ?: "Failed to send reset link" }
                            resetLoading = false
                        }
                    },
                    enabled = !resetLoading,
                    shape = CircleShape
                ) {
                    Text(stringResource(R.string.send_reset_link))
                }
            }
        )
    }
}

suspend fun launchGoogleSignIn(
    activity: Activity,
    authRepo: AuthRepository,
    webClientId: String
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
