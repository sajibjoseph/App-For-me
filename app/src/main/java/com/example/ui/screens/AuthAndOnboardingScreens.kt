package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.core.attemptAutoSignIn
import com.example.core.onGoogleSignInClicked
import com.example.core.sendPasswordReset
import com.example.core.signInWithEmail
import com.example.core.signUpWithEmail
import com.example.ui.components.LedgerCard
import com.example.ui.components.ledgerChoiceChipBorder
import com.example.ui.components.ledgerChoiceChipColors
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.Obsidian950
import com.example.ui.theme.RoomLedgerThemeTokens
import kotlinx.coroutines.launch

@Composable
fun AuthScreen(
    onJoinRoommateWithCode: suspend (code: String, username: String) -> Result<Unit>,
    onOpenEmailSignIn: () -> Unit,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var homeownerCode by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var isJoiningCode by remember { mutableStateOf(false) }
    var isSigningInGoogle by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val anyAuthBusy = isJoiningCode || isSigningInGoogle

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = { },
            scope = scope
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Brand header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ReceiptLong,
                        contentDescription = "RoomLedger logo",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Sleek monochrome obsidian-silver hero illustration
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .border(
                        width = 1.dp,
                        color = RoomLedgerThemeTokens.extended.cardBorder.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(22.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_onboarding_hero_mono),
                    contentDescription = "RoomLedger shared household finance illustration",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Obsidian950.copy(alpha = 0.76f))
                            )
                        )
                )
                Surface(
                    color = Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp)
                ) {
                    Text(
                        text = "No Sign-Up Needed for Roommates",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.auth_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (errorMessage != null) {
                Surface(
                    color = RoomLedgerThemeTokens.extended.negativeContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = RoomLedgerThemeTokens.extended.negative,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // 1. Primary Card: Roommate Join with Homeowner Code + Username (Zero Signup)
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = stringResource(R.string.auth_join_roommate_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                    }

                    OutlinedTextField(
                        value = homeownerCode,
                        onValueChange = {
                            errorMessage = null
                            homeownerCode = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(10)
                        },
                        label = { Text(stringResource(R.string.auth_homeowner_code_label)) },
                        placeholder = { Text("e.g., K7M9P4X2") },
                        textStyle = MonoAmountMedium,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("homeowner_code_input")
                    )

                    OutlinedTextField(
                        value = username,
                        onValueChange = {
                            errorMessage = null
                            username = it.take(60)
                        },
                        label = { Text(stringResource(R.string.auth_username_label)) },
                        placeholder = { Text("e.g., Alif or Moudud") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Person, contentDescription = null)
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("roommate_username_input")
                    )

                    Button(
                        onClick = {
                            errorMessage = null
                            isJoiningCode = true
                            scope.launch {
                                val res = onJoinRoommateWithCode(homeownerCode, username)
                                isJoiningCode = false
                                res.onFailure { err ->
                                    errorMessage = err.localizedMessage ?: "Could not join room. Check your Homeowner Code."
                                }
                            }
                        },
                        enabled = !anyAuthBusy && homeownerCode.length >= 6 && username.trim().isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("join_with_code_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isJoiningCode) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.auth_enter_room_button),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            // Divider between Roommate Join & Homeowner Sign-In
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HorizontalDivider(modifier = Modifier.weight(1f))
                Text(
                    text = "HOMEOWNER",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.weight(1f))
            }

            // 2. Homeowner Sign-In Section (Only Homeowner Signs Up / Signs In)
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.HomeWork,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Are you the Homeowner?",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            errorMessage = null
                            isSigningInGoogle = true
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isSigningInGoogle = false
                                    onAuthSuccess()
                                },
                                onAuthError = { msg ->
                                    isSigningInGoogle = false
                                    errorMessage = msg
                                },
                                scope = scope,
                                onAuthCancelled = {
                                    isSigningInGoogle = false
                                }
                            )
                        },
                        enabled = !anyAuthBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("google_sign_in_button"),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.25.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        if (isSigningInGoogle) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.auth_sign_in_google),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    FilledTonalButton(
                        onClick = onOpenEmailSignIn,
                        enabled = !anyAuthBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("open_email_auth_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Email,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.auth_sign_in_email),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun EmailAuthScreen(
    onBack: () -> Unit,
    onAuthSuccess: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var isCreatingEmailAccount by remember { mutableStateOf(false) }
    var emailDisplayName by remember { mutableStateOf("") }
    var emailInput by remember { mutableStateOf("") }
    var passwordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isEmailAuthBusy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = !isEmailAuthBusy) {
        onBack()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Top bar with Back navigation
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, RoomLedgerThemeTokens.extended.cardBorder)
                ) {
                    IconButton(
                        onClick = { if (!isEmailAuthBusy) onBack() },
                        enabled = !isEmailAuthBusy,
                        modifier = Modifier.testTag("email_auth_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to sign in options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isCreatingEmailAccount) {
                            "Create Homeowner Account"
                        } else {
                            "Homeowner Email Sign-In"
                        },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = if (isCreatingEmailAccount) {
                    "Create an account with your email and password to manage your household ledger."
                } else {
                    "Sign in with your homeowner email and password to access your household ledger."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (errorMessage != null) {
                Surface(
                    color = RoomLedgerThemeTokens.extended.negativeContainer,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = RoomLedgerThemeTokens.extended.negative,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (infoMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = infoMessage!!,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !isCreatingEmailAccount,
                            onClick = {
                                errorMessage = null
                                infoMessage = null
                                isCreatingEmailAccount = false
                            },
                            label = {
                                Text(
                                    text = "Sign In",
                                    fontWeight = if (!isCreatingEmailAccount) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = ledgerChoiceChipColors(),
                            border = ledgerChoiceChipBorder(!isCreatingEmailAccount),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("email_mode_signin_chip")
                        )
                        FilterChip(
                            selected = isCreatingEmailAccount,
                            onClick = {
                                errorMessage = null
                                infoMessage = null
                                isCreatingEmailAccount = true
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.auth_create_account),
                                    fontWeight = if (isCreatingEmailAccount) FontWeight.SemiBold else FontWeight.Normal
                                )
                            },
                            colors = ledgerChoiceChipColors(),
                            border = ledgerChoiceChipBorder(isCreatingEmailAccount),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("email_mode_signup_chip")
                        )
                    }

                    if (isCreatingEmailAccount) {
                        OutlinedTextField(
                            value = emailDisplayName,
                            onValueChange = {
                                errorMessage = null
                                emailDisplayName = it.take(80)
                            },
                            label = { Text(stringResource(R.string.auth_display_name_label)) },
                            placeholder = { Text("e.g., Sajib") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Person, contentDescription = null)
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("email_auth_name_input")
                        )
                    }

                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = {
                            errorMessage = null
                            infoMessage = null
                            emailInput = it.take(160)
                        },
                        label = { Text(stringResource(R.string.auth_email_label)) },
                        placeholder = { Text("you@example.com") },
                        leadingIcon = {
                            Icon(Icons.Rounded.Email, contentDescription = null)
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("email_auth_email_input")
                    )

                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = {
                            errorMessage = null
                            infoMessage = null
                            passwordInput = it.take(128)
                        },
                        label = { Text(stringResource(R.string.auth_password_label)) },
                        placeholder = {
                            Text(if (isCreatingEmailAccount) "At least 6 characters" else "Enter your password")
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.Lock, contentDescription = null)
                        },
                        trailingIcon = {
                            IconButton(
                                onClick = { passwordVisible = !passwordVisible },
                                modifier = Modifier.testTag("email_auth_password_visibility_toggle")
                            ) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("email_auth_password_input")
                    )

                    if (!isCreatingEmailAccount) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = {
                                    errorMessage = null
                                    infoMessage = null
                                    isEmailAuthBusy = true
                                    sendPasswordReset(
                                        email = emailInput,
                                        onSent = { msg ->
                                            isEmailAuthBusy = false
                                            infoMessage = msg
                                        },
                                        onError = { err ->
                                            isEmailAuthBusy = false
                                            errorMessage = err
                                        },
                                        scope = scope
                                    )
                                },
                                enabled = !isEmailAuthBusy,
                                modifier = Modifier.testTag("email_auth_forgot_password_button")
                            ) {
                                Text(stringResource(R.string.auth_forgot_password))
                            }
                        }
                    }

                    Button(
                        onClick = {
                            errorMessage = null
                            infoMessage = null
                            isEmailAuthBusy = true
                            if (isCreatingEmailAccount) {
                                signUpWithEmail(
                                    displayName = emailDisplayName,
                                    email = emailInput,
                                    password = passwordInput,
                                    onAuthSuccess = {
                                        isEmailAuthBusy = false
                                        onAuthSuccess()
                                    },
                                    onAuthError = { err ->
                                        isEmailAuthBusy = false
                                        errorMessage = err
                                    },
                                    scope = scope
                                )
                            } else {
                                signInWithEmail(
                                    email = emailInput,
                                    password = passwordInput,
                                    onAuthSuccess = {
                                        isEmailAuthBusy = false
                                        onAuthSuccess()
                                    },
                                    onAuthError = { err ->
                                        isEmailAuthBusy = false
                                        errorMessage = err
                                    },
                                    scope = scope
                                )
                            }
                        },
                        enabled = !isEmailAuthBusy && emailInput.trim().isNotEmpty() && passwordInput.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("email_auth_submit_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (isEmailAuthBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(
                                text = if (isCreatingEmailAccount) {
                                    stringResource(R.string.auth_create_account)
                                } else {
                                    stringResource(R.string.auth_sign_in_email)
                                },
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }

            TextButton(
                onClick = { if (!isEmailAuthBusy) onBack() },
                enabled = !isEmailAuthBusy,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .testTag("email_auth_return_button")
            ) {
                Text("Back to all sign-in options")
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
fun HouseholdOnboardingScreen(
    userName: String,
    isBusy: Boolean,
    onCreateHousehold: (roomName: String, roommatesCsv: String, currency: String) -> Unit,
    onSignOut: () -> Unit
) {
    var roomName by remember { mutableStateOf("") }
    var roommatesCsv by remember { mutableStateOf("") }
    var currencySymbol by remember { mutableStateOf("$") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Homeowner · ${userName.ifBlank { "Account" }}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.onboarding_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                TextButton(
                    onClick = onSignOut,
                    modifier = Modifier.testTag("onboarding_sign_out_button")
                ) {
                    Text(stringResource(R.string.action_sign_out))
                }
            }

            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "Create your shared monthly ledger",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Includes fixed House Rent ($935.00) and Internet ($40.21) monthly splits. Your roommates can join anytime using just your Homeowner Code and their username.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = roomName,
                        onValueChange = { roomName = it.take(60) },
                        label = { Text(stringResource(R.string.onboarding_room_name_label)) },
                        placeholder = { Text("e.g., MARFA or Apt 4B") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("room_name_input")
                    )
                    OutlinedTextField(
                        value = roommatesCsv,
                        onValueChange = { roommatesCsv = it },
                        label = { Text(stringResource(R.string.onboarding_roommates_hint)) },
                        placeholder = { Text("e.g., Alif, Moudud") },
                        supportingText = {
                            Text("Pre-add roommate names now, or let them enter their username with your Homeowner Code.")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("roommates_csv_input")
                    )
                    OutlinedTextField(
                        value = currencySymbol,
                        onValueChange = { currencySymbol = it.take(3) },
                        label = { Text("Currency Symbol") },
                        singleLine = true,
                        modifier = Modifier.width(140.dp)
                    )
                    Button(
                        onClick = {
                            onCreateHousehold(
                                roomName.ifBlank { "Our Home" },
                                roommatesCsv,
                                currencySymbol
                            )
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("create_household_button")
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(stringResource(R.string.onboarding_create_button))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
