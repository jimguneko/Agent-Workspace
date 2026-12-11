package com.bubu.agentworkspace.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.security.AppLockManager
import com.bubu.agentworkspace.security.LockMethod
import com.bubu.agentworkspace.security.PinResult
import kotlinx.coroutines.launch

/**
 * Lock screens (docs/11). Shown BEFORE any app content.
 *
 * - [LockSetupScreen]: first launch after install / v1.1 update.
 *   The user picks fingerprint/face (when the device offers it),
 *   an in-app PIN, or "Not now" (lock stays off, can be turned on
 *   later from the Session screen).
 * - [AppLockScreen]: every cold start (and after 60 s in background)
 *   while the lock is on. Biometric users get the system prompt
 *   (fingerprint / face / device PIN-pattern-password); PIN users
 *   type the in-app PIN, with the 5-wrong = 15-minute lockout.
 */

/** First-run setup. [onPinCreated] receives the new PIN (4–6 digits). */
@Composable
fun LockSetupScreen(
    biometricAvailable: Boolean,
    onUseBiometric: () -> Unit,
    onPinCreated: (String) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPinForm by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Lock Agent Workspace", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Protect your agents and API keys. Unlock with your fingerprint, " +
                "face, or a PIN every time the app opens.",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(24.dp))
        if (showPinForm) {
            PinCreateForm(
                title = "Create an app PIN",
                onPinCreated = onPinCreated,
                onCancel = { showPinForm = false },
            )
        } else {
            if (biometricAvailable) {
                Button(onClick = onUseBiometric, modifier = Modifier.fillMaxWidth()) {
                    Text("Use fingerprint / face")
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Falls back to your device PIN, pattern, or password.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
            }
            OutlinedButton(
                onClick = { showPinForm = true },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Use an app PIN instead") }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onSkip) { Text("Not now") }
        }
    }
}

@Composable
fun PinCreateForm(
    title: String,
    onPinCreated: (String) -> Unit,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "4–6 digits. Only a salted hash is stored — never the PIN itself.",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) pin = it },
            label = { Text("New PIN") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = confirm,
            onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) confirm = it },
            label = { Text("Repeat PIN") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = {
                when {
                    pin.length < AppLockManager.MIN_PIN_LENGTH -> error = "PIN must be 4–6 digits."
                    pin != confirm -> error = "PINs do not match."
                    else -> onPinCreated(pin)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Save PIN") }
        if (onCancel != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}

/**
 * The gate screen. Biometric method: the system prompt is launched
 * automatically once; if the user cancels, a retry button appears.
 * PIN method: type the PIN; lockout and remaining attempts are shown.
 * [onRequestBiometric] must show the system prompt and call its
 * callback with true on success. [onUnlocked] fires on success.
 */
@Composable
fun AppLockScreen(
    method: LockMethod,
    onRequestBiometric: ((Boolean) -> Unit) -> Unit,
    manager: AppLockManager,
    onUnlocked: () -> Unit,
    onCancel: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var pin by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var biometricLaunched by remember { mutableStateOf(false) }
    var biometricFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(method) {
        if (method == LockMethod.BIOMETRIC && !biometricLaunched) {
            biometricLaunched = true
            onRequestBiometric { success ->
                if (success) onUnlocked() else biometricFailed = true
            }
        }
    }

    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Agent Workspace", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Locked. Unlock to continue.", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(24.dp))
        when (method) {
            LockMethod.BIOMETRIC -> {
                if (biometricFailed) {
                    Text(
                        "Authentication was cancelled or failed. " +
                            "You can also use your device PIN, pattern, or password.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = {
                        biometricFailed = false
                        onRequestBiometric { success ->
                            if (success) onUnlocked() else biometricFailed = true
                        }
                    }) { Text("Try again") }
                } else {
                    Text(
                        "Use your fingerprint, face, or device PIN / pattern / password.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            LockMethod.PIN -> {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6 && it.all { c -> c.isDigit() }) pin = it },
                    label = { Text("App PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                message?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        scope.launch {
                            when (val result = manager.verifyPin(pin)) {
                                PinResult.Success -> onUnlocked()
                                is PinResult.Wrong -> {
                                    pin = ""
                                    message = "Wrong PIN. ${result.remaining} attempt(s) left before a 15-minute lockout."
                                }
                                is PinResult.LockedOut -> {
                                    pin = ""
                                    val minutes = ((result.untilMillis - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)
                                    message = "Too many wrong attempts. Try again in about $minutes minute(s)."
                                }
                            }
                        }
                    },
                    enabled = pin.length >= AppLockManager.MIN_PIN_LENGTH,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Unlock") }
                Spacer(Modifier.height(16.dp))
                Text(
                    "Forgot your PIN? There is no reset inside the app. " +
                        "Clearing the app's data (or reinstalling) removes the lock — " +
                        "and the local workspace with it.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        if (onCancel != null) {
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        }
    }
}
