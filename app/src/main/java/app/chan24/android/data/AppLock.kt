package app.chan24.android.data

import android.content.Context
import androidx.biometric.BiometricManager

/** Authenticators accepted for the app lock: device biometrics or the device PIN/pattern/password. */
internal const val APP_LOCK_AUTHENTICATORS: Int =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

/** True when the device can authenticate the user, so enabling the lock cannot lock them out. */
fun appLockAvailable(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(APP_LOCK_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
