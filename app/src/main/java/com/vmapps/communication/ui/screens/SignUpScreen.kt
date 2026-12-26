package com.vmapps.communication.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.vmapps.communication.R
import com.vmapps.communication.auth.AuthRepository
import com.vmapps.communication.ui.components.SoftTextField
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignUpScreen(
    authRepo: AuthRepository,
    onBack: () -> Unit,
    onAccountCreated: (createdEmail: String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var handle by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val enterName = stringResource(R.string.enter_full_name)
    val handleMin = stringResource(R.string.handle_min_len)
    val enterEmail = stringResource(R.string.enter_valid_email)
    val emailAlreadyExists = stringResource(R.string.email_already_exists)
    val handleAlreadyExists = stringResource(R.string.handle_already_exists)
    val passMin = stringResource(R.string.password_min_len)

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.create_account),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = stringResource(R.string.sign_up_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SoftTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = stringResource(R.string.display_name),
                        leadingIcon = Icons.Default.Person,
                        showClear = true
                    )
                    SoftTextField(
                        value = handle,
                        onValueChange = { handle = it },
                        placeholder = stringResource(R.string.handle_hint),
                        leadingIcon = Icons.Default.AlternateEmail,
                        showClear = true
                    )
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

                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = {
                            val cleanName = name.trim()
                            val cleanHandle = handle.trim().lowercase().replace(Regex("[^a-z0-9._]"), "")
                            val cleanEmail = email.trim()
                            when {
                                cleanName.isBlank() -> { errorMsg = enterName; return@Button }
                                cleanHandle.length < 3 -> { errorMsg = handleMin; return@Button }
                                cleanEmail.isBlank() || !cleanEmail.contains("@") -> { errorMsg = enterEmail; return@Button }
                                password.length < 6 -> { errorMsg = passMin; return@Button }
                            }
                            loading = true
                            errorMsg = null
                            scope.launch {
                                val available = authRepo.isHandleAvailable(cleanHandle).getOrElse { true }
                                if (!available) {
                                    errorMsg = handleAlreadyExists
                                    loading = false
                                    return@launch
                                }
                                authRepo.signUpEmail(cleanEmail, password)
                                    .onSuccess {
                                        authRepo.claimHandleAndSaveProfile(cleanName, cleanHandle, "")
                                            .onSuccess {
                                                authRepo.signOut()
                                                onAccountCreated(cleanEmail)
                                            }
                                            .onFailure { err ->
                                                authRepo.signOut()
                                                val m = err.localizedMessage.orEmpty().lowercase()
                                                errorMsg = if ("already taken" in m || "handle_taken" in m) {
                                                    handleAlreadyExists
                                                } else {
                                                    err.localizedMessage ?: "Could not save profile"
                                                }
                                            }
                                    }
                                    .onFailure { err ->
                                        val m = err.localizedMessage.orEmpty().lowercase()
                                        errorMsg = if ("already in use" in m || "already exists" in m || "collision" in m) {
                                            emailAlreadyExists
                                        } else {
                                            err.localizedMessage ?: "Account creation failed"
                                        }
                                    }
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
                                text = stringResource(R.string.create_account),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
