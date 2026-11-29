package app.paisapilot

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val magic = "PAISAPILOT1".toByteArray()

internal fun crypt(input: ByteArray, password: String, encrypt: Boolean): ByteArray {
    val offset = magic.size
    if (!encrypt) require(input.size >= offset + 44 && input.copyOfRange(0, offset).contentEquals(magic))
    val random = SecureRandom()
    val salt = if (encrypt) ByteArray(16).also(random::nextBytes) else input.copyOfRange(offset, offset + 16)
    val iv = if (encrypt) ByteArray(12).also(random::nextBytes) else input.copyOfRange(offset + 16, offset + 28)
    val spec = PBEKeySpec(password.toCharArray(), salt, 600_000, 256)
    val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    key.fill(0)
    cipher.updateAAD(magic)
    return if (encrypt) magic + salt + iv + cipher.doFinal(input) else cipher.doFinal(input, offset + 28, input.size - offset - 28)
}

