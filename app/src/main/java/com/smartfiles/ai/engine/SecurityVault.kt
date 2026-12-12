package com.smartfiles.ai.engine

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class SecurityVault(private val context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("smartfiles_security", Context.MODE_PRIVATE)

    private val wordBank = listOf(
        "alpha", "cedar", "orbit", "prism", "river", "amber", "frost", "spark",
        "lotus", "delta", "pearl", "maple", "cloud", "haven", "stone", "flame",
        "coral", "nexus", "ridge", "bloom", "swift", "lunar", "crest", "olive"
    )

    val vaultDir: File
        get() = File(context.filesDir, ".vault").apply { mkdirs() }

    init {
        if (!prefs.contains("master_pin_hash")) {
            setMasterPin("1234")
        }
        if (!prefs.contains("recovery_key")) {
            generateAndSaveRecoveryKey()
        }
    }

    fun hashSecret(secret: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun setMasterPin(pin: String) {
        prefs.edit().putString("master_pin_hash", hashSecret(pin)).apply()
    }

    fun verifyMasterPin(pin: String): Boolean {
        return prefs.getString("master_pin_hash", "") == hashSecret(pin)
    }

    fun setRecoveryEmail(email: String) {
        prefs.edit().putString("recovery_email", email.trim()).apply()
    }

    fun getRecoveryEmail(): String = prefs.getString("recovery_email", "") ?: ""

    fun getRecoveryKey(): String = prefs.getString("recovery_key", "") ?: generateAndSaveRecoveryKey()

    private fun generateAndSaveRecoveryKey(): String {
        val random = SecureRandom()
        val key = (1..12).joinToString(" ") { wordBank[random.nextInt(wordBank.size)] }
        prefs.edit().putString("recovery_key", key).apply()
        return key
    }

    fun recoverWithKey(enteredKey: String, newPin: String): Boolean {
        val saved = getRecoveryKey().trim().lowercase()
        return if (enteredKey.trim().lowercase() == saved && newPin.length >= 4) {
            setMasterPin(newPin)
            true
        } else {
            false
        }
    }

    private fun deriveAesKey(): SecretKeySpec {
        val seed = prefs.getString("master_pin_hash", "smartfiles_default_key") ?: "smartfiles_default_key"
        val keyBytes = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray())
        return SecretKeySpec(keyBytes, "AES")
    }

    /** Encrypts a file into the Private Vault using AES-256-GCM and removes original */
    fun moveToEncryptedVault(sourceFile: File): Boolean {
        if (!sourceFile.exists() || !sourceFile.isFile) return false
        return try {
            val plainBytes = sourceFile.readBytes()
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, deriveAesKey(), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(plainBytes)

            val outFile = File(vaultDir, "${System.currentTimeMillis()}_${sourceFile.name}.sfvault")
            outFile.outputStream().use { out ->
                out.write(iv)
                out.write(encrypted)
            }
            sourceFile.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    /** Decrypts a vault file back to destination directory */
    fun exportFromVault(vaultFile: File, targetDir: File): File? {
        if (!vaultFile.exists()) return null
        return try {
            val allBytes = vaultFile.readBytes()
            val iv = allBytes.copyOfRange(0, 12)
            val cipherText = allBytes.copyOfRange(12, allBytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deriveAesKey(), GCMParameterSpec(128, iv))
            val decrypted = cipher.doFinal(cipherText)

            val originalName = vaultFile.name
                .substringAfter("_")
                .removeSuffix(".sfvault")
            targetDir.mkdirs()
            val outFile = File(targetDir, originalName)
            outFile.writeBytes(decrypted)
            vaultFile.delete()
            outFile
        } catch (_: Exception) {
            null
        }
    }

    fun listVaultFiles(): List<File> {
        return vaultDir.listFiles()?.filter { it.name.endsWith(".sfvault") }?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun canUseBiometrics(): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticateBiometric(
        activity: FragmentActivity,
        title: String = "Unlock Private Vault",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("Authenticate using fingerprint or face")
            .setNegativeButtonText("Use PIN")
            .build()
        prompt.authenticate(info)
    }
}
