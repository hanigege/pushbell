package io.element.android.libraries.matrix.impl.encryption

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigInteger
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.encoding.Base64

private const val BASE58_ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
private val keyDescriptionJson = Json { ignoreUnknownKeys = true }

@Serializable
private data class DefaultSecretStorageKey(val key: String)

@Serializable
private data class SecretStorageKeyDescription(
    val algorithm: String,
    val iv: String? = null,
    val mac: String? = null,
    val passphrase: SecretStoragePassphrase? = null,
)

@Serializable
private data class SecretStoragePassphrase(
    val algorithm: String,
    val salt: String,
    val iterations: Int,
    val bits: Int = 256,
)

internal fun secretStorageKeyId(content: String): String =
    keyDescriptionJson.decodeFromString<DefaultSecretStorageKey>(content).key.also {
        require(it.isNotBlank()) { "Secret storage default key ID is empty" }
    }

/** 按 Matrix Secrets 规范验证校验字节和账号 MAC；不读取或解密用户消息。 */
internal fun matchesSecretStorageKey(input: String, description: String): Boolean {
    if (input.isBlank()) return false
    val keyDescription = keyDescriptionJson.decodeFromString<SecretStorageKeyDescription>(description)
    require(keyDescription.algorithm == "m.secret_storage.v1.aes-hmac-sha2") { "Unsupported secret storage algorithm" }
    val key = decodeRecoveryKey(input) ?: keyDescription.passphrase?.let { derivePassphraseKey(input, it) } ?: return false
    try {
        // 规范允许旧账号省略 IV/MAC，此时只能检查密钥格式，最终仍由 SDK 恢复流程确认。
        if (keyDescription.iv == null || keyDescription.mac == null) return true
        val base64 = Base64.Default.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
        val iv = base64.decode(keyDescription.iv)
        val expectedMac = base64.decode(keyDescription.mac)
        require(iv.size == 16 && expectedMac.size == 32) { "Invalid secret storage IV or MAC length" }
        val extractedKey = hmacSha256(ByteArray(32), key)
        val aesKey = hmacSha256(extractedKey, byteArrayOf(1))
        val macKey = hmacSha256(extractedKey, aesKey + byteArrayOf(2))
        try {
            val cipher = Cipher.getInstance("AES/CTR/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(aesKey, "AES"), IvParameterSpec(iv))
            return MessageDigest.isEqual(expectedMac, hmacSha256(macKey, cipher.doFinal(ByteArray(32))))
        } finally {
            extractedKey.fill(0)
            aesKey.fill(0)
            macKey.fill(0)
        }
    } finally {
        key.fill(0)
    }
}

private fun decodeRecoveryKey(input: String): ByteArray? {
    val compactKey = input.filterNot(Char::isWhitespace)
    if (compactKey.length != 48 || compactKey.any { it !in BASE58_ALPHABET }) return null
    val value = compactKey.fold(BigInteger.ZERO) { number, char ->
        number * BigInteger.valueOf(58) + BigInteger.valueOf(BASE58_ALPHABET.indexOf(char).toLong())
    }
    // BigInteger 的正数编码可能带符号占位字节，去掉后必须恰好为头部、32 字节密钥与校验字节。
    val encoded = value.toByteArray()
    val decoded = if (encoded.first() == 0.toByte()) encoded.copyOfRange(1, encoded.size) else encoded
    return try {
        if (decoded.size != 35 || decoded[0] != 0x8B.toByte() || decoded[1] != 1.toByte() ||
            decoded.fold(0) { parity, byte -> parity xor byte.toInt() } != 0
        ) {
            null
        } else {
            decoded.copyOfRange(2, 34)
        }
    } finally {
        encoded.fill(0)
        decoded.fill(0)
    }
}

private fun derivePassphraseKey(input: String, passphrase: SecretStoragePassphrase): ByteArray {
    require(passphrase.algorithm == "m.pbkdf2" && passphrase.bits == 256 && passphrase.iterations > 0) {
        "Unsupported secret storage passphrase parameters"
    }
    // Android 7 尚未提供 PBKDF2WithHmacSHA512 工厂，使用所有支持版本都有的 HmacSHA512 完成同一标准运算。
    val password = input.toByteArray(Charsets.UTF_8)
    val prf = Mac.getInstance("HmacSHA512")
    try {
        prf.init(SecretKeySpec(password, "HmacSHA512"))
    } finally {
        password.fill(0)
    }
    var block = prf.doFinal(passphrase.salt.toByteArray(Charsets.UTF_8) + byteArrayOf(0, 0, 0, 1))
    val result = block.copyOf(32)
    repeat(passphrase.iterations - 1) {
        val nextBlock = prf.doFinal(block)
        block.fill(0)
        block = nextBlock
        for (index in result.indices) result[index] = (result[index].toInt() xor block[index].toInt()).toByte()
    }
    block.fill(0)
    return result
}

private fun hmacSha256(key: ByteArray, message: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key, "HmacSHA256"))
    doFinal(message)
}
