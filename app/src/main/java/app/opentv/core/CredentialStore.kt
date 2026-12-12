package app.opentv.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun encrypt(value: String): String

    fun decrypt(value: String): String
}

/** An AndroidKeyStore key never enters preferences or backups. No plaintext fallback. */
class AndroidSecretCipher : SecretCipher {
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(ALIAS, null) as? SecretKey)
            ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                .apply {
                    init(
                        KeyGenParameterSpec.Builder(
                                ALIAS,
                                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                            )
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setRandomizedEncryptionRequired(true)
                            .build(),
                    )
                }
                .generateKey()
    }

    @Synchronized
    override fun encrypt(value: String): String {
        val cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) +
            ":" +
            Base64.encodeToString(cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }

    @Synchronized
    override fun decrypt(value: String): String {
        val parts = value.split(':', limit = 2)
        require(parts.size == 2)
        val cipher =
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(
                    Cipher.DECRYPT_MODE,
                    key(),
                    GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)),
                )
            }
        return cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }

    private companion object {
        const val ALIAS = "zeno.tmdb.credential.v1"
    }
}

class CredentialStore(context: Context, private val cipher: SecretCipher = AndroidSecretCipher()) {
    private val prefs = context.getSharedPreferences("zeno_credentials", Context.MODE_PRIVATE)

    fun read(): String =
        prefs
            .getString("tmdb", null)
            ?.let { runCatching { cipher.decrypt(it) }.getOrNull() }
            .orEmpty()

    fun save(value: String): Boolean = runCatching {
        if (value.isBlank()) prefs.edit().remove("tmdb").commit()
        else prefs.edit().putString("tmdb", cipher.encrypt(value.trim())).commit()
    }
        .getOrDefault(false)
}
