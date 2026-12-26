package com.vmapps.communication.ui.screens

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.data.PreferencesManager
import com.vmapps.communication.ui.components.LanguageTogglePill
import com.vmapps.communication.ui.components.SoftTextField
import com.vmapps.communication.ui.components.TonalIconBadge
import kotlinx.coroutines.launch

private const val GOOGLE_WEB_CLIENT_ID =
    "32459023791-76cfmicloivf3ed8vag2oomlq6uveuf3.apps.googleusercontent.com"

@Composable
fun LoginScreen(
    prefs: PreferencesManager,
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
    val lang by prefs.languageFlow.collectAsState(initial = "en")
    val focusManager = LocalFocusManager.current

    val enterValidEmail = stringResource(R.string.enter_valid_email)
    val passwordMinLen = stringResource(R.string.password_min_len)

    val triggerSignIn: () -> Unit = {
        focusManager.clearFocus()
        val trimmedEmail = email.trim()
        when {
            trimmedEmail.isBlank() || !trimmedEmail.contains("@") -> errorMsg = enterValidEmail
            password.length < 6 -> errorMsg = passwordMinLen
            !loading -> {
                loading = true
                errorMsg = null
                bannerMsg = null
                scope.launch {
                    authRepo.signInEmail(trimmedEmail, password)
                        .onSuccess {
                            val profile = authRepo.fetchMyProfile().getOrNull()
                            onSignedIn(profile == null || profile.handle.isBlank())
                        }
                        .onFailure { errorMsg = friendlyAuthError(it, lang) }
                    loading = false
                }
            }
        }
    }
    val bgColor = MaterialTheme.colorScheme.background
    val heroTint = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        // Soft ambient accent gradient wash across the top hero
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(heroTint, Color.Transparent)
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 22.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                LanguageTogglePill(
                    selectedLang = lang,
                    onSelect = { selected -> scope.launch { prefs.setLanguage(selected) } }
                )
            }
            Spacer(Modifier.height(10.dp))

            // Glowing brand hero badge
            Box(
                modifier = Modifier
                    .size(104.dp)
                    .clip(RoundedCornerShape(32.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.brand_logo),
                        contentDescription = stringResource(R.string.app_name),
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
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

            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeroPill(Icons.Default.Bolt, stringResource(R.string.pill_fast))
                HeroPill(Icons.Default.Shield, stringResource(R.string.pill_private))
                HeroPill(Icons.Default.Block, stringResource(R.string.pill_adfree))
            }

            Spacer(Modifier.height(24.dp))

            // Floating Login Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                shadowElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (!bannerMsg.isNullOrBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(14.dp),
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
                        onValueChange = { email = it; if (errorMsg != null) errorMsg = null },
                        placeholder = stringResource(R.string.email),
                        leadingIcon = Icons.Default.Email,
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                        onImeAction = { focusManager.moveFocus(FocusDirection.Down) },
                        showClear = true
                    )
                    SoftTextField(
                        value = password,
                        onValueChange = { password = it; if (errorMsg != null) errorMsg = null },
                        placeholder = stringResource(R.string.password),
                        leadingIcon = Icons.Default.Lock,
                        isPassword = true,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        onImeAction = triggerSignIn
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { showResetDialog = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.forgot_password),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = errorMsg != null,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = errorMsg.orEmpty(),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { errorMsg = null },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.close),
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Refined balanced CTA pill (not a heavy dull full-edge slab)
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Button(
                            onClick = triggerSignIn,
                            enabled = !loading,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth(0.82f)
                                .height(48.dp)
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
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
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

            Spacer(Modifier.height(14.dp))

            Surface(
                onClick = {
                    if (!loading) {
                        scope.launch {
                            loading = true
                            errorMsg = null
                            bannerMsg = null
                            launchGoogleSignIn(activity, authRepo, GOOGLE_WEB_CLIENT_ID)
                                .onSuccess {
                                    val profile = authRepo.fetchMyProfile().getOrNull()
                                    onSignedIn(profile == null || profile.handle.isBlank())
                                }
                                .onFailure { errorMsg = friendlyAuthError(it, lang) }
                            loading = false
                        }
                    }
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .height(48.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = 20.dp)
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
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            Spacer(Modifier.weight(1f, fill = true))
            Spacer(Modifier.height(18.dp))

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

@Composable
private fun HeroPill(icon: ImageVector, label: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        shape = CircleShape,
        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

private fun friendlyAuthError(raw: Throwable?, lang: String): String {
    val msg = raw?.localizedMessage.orEmpty().lowercase()
    val isHi = lang == "hi"
    return when {
        "network" in msg || "unable to resolve" in msg || "timeout" in msg ->
            if (isHi) "इंटरनेट कनेक्शन जाँचकर फिर कोशिश करें।" else "Please check your internet connection and try again."
        "password" in msg || "credential" in msg || "user-not-found" in msg || "invalid" in msg ->
            if (isHi) "ईमेल या पासवर्ड सही नहीं है।" else "Incorrect email or password."
        "certificate hash" in msg || "reauth" in msg || "16" in msg ->
            if (isHi) "Google साइन-इन अभी पूरा नहीं हो सका। कृपया फिर कोशिश करें।" else "Google sign-in couldn't be completed right now. Please try again."
        "cancel" in msg ->
            if (isHi) "साइन-इन रद्द कर दिया गया।" else "Sign-in was cancelled."
        else ->
            raw?.localizedMessage?.takeIf { it.isNotBlank() }
                ?: if (isHi) "साइन-इन पूरा नहीं हो सका।" else "Sign-in failed. Please try again."
    }
}

suspend fun launchGoogleSignIn(
    activity: Activity,
    authRepo: AuthRepository,
    webClientId: String
): Result<Unit> {
    return authRepo.signInWithGoogleOAuth(activity)
}
