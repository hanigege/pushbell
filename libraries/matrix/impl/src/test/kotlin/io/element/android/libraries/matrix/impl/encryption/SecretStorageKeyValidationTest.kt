package io.element.android.libraries.matrix.impl.encryption

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class SecretStorageKeyValidationTest {
    // 使用 Node.js crypto 独立生成的公开测试向量，不包含用户密钥。
    private val recoveryKey = "EsSzykH7LCZx7CaecmKDwcmYJRXiYbtu8iQ3t8EznRwKpUY1"
    private val description = """{
        "algorithm":"m.secret_storage.v1.aes-hmac-sha2",
        "name":"test key",
        "iv":"AAAAAAAAAAAAAAAAAAAAAA==",
        "mac":"Gv+0yDqPNdj9zSgvL1FUew0ODALBHY/PO5cLnkGX55w="
    }"""

    @Test
    fun `匹配账号的密钥接受空格换行和两种 Base64 填充形式`() {
        assertThat(matchesSecretStorageKey(recoveryKey, description)).isTrue()
        assertThat(matchesSecretStorageKey(recoveryKey.chunked(4).joinToString(" \n"), description)).isTrue()
        assertThat(matchesSecretStorageKey(recoveryKey, description.replace("=", ""))).isTrue()
    }

    @Test
    fun `格式完整但属于其他账号的密钥不可通过`() {
        assertThat(matchesSecretStorageKey("EsTDWAEuMA9E8kSzjP96W6ZzhzKLMK87WRss7KeKJKnfPkjB", description)).isFalse()
    }

    @Test
    fun `空值不完整非法字符和错误校验字节不可通过`() {
        for (input in listOf("", " \n", "1234", recoveryKey.dropLast(1), recoveryKey.dropLast(1) + "2", "0".repeat(48), "a".repeat(48))) {
            assertThat(matchesSecretStorageKey(input, description)).isFalse()
        }
    }

    @Test
    fun `保留恢复口令支持并拒绝错误口令`() {
        val passphraseDescription = description
            .replace("Gv+0yDqPNdj9zSgvL1FUew0ODALBHY/PO5cLnkGX55w=", "VnusK0D04dVNXUgdAVjP9x+pOvkgRJ95jFl4FYh7j9Y=")
            .replace("\"name\":\"test key\",", "\"passphrase\":{\"algorithm\":\"m.pbkdf2\",\"salt\":\"test-salt\",\"iterations\":1000},")
        assertThat(matchesSecretStorageKey("a test recovery passphrase", passphraseDescription)).isTrue()
        assertThat(matchesSecretStorageKey("a wrong recovery passphrase", passphraseDescription)).isFalse()
    }

    @Test
    fun `旧账号没有校验数据时遵守 Matrix 兼容规则但仍检查密钥校验字节`() {
        val legacyDescription = """{"algorithm":"m.secret_storage.v1.aes-hmac-sha2"}"""
        assertThat(matchesSecretStorageKey(recoveryKey, legacyDescription)).isTrue()
        assertThat(matchesSecretStorageKey(recoveryKey.dropLast(1) + "2", legacyDescription)).isFalse()
    }

    @Test
    fun `不支持的算法与损坏的账号描述显式失败`() {
        assertThrows(IllegalArgumentException::class.java) {
            matchesSecretStorageKey(recoveryKey, description.replace("aes-hmac-sha2", "unsupported"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            matchesSecretStorageKey(recoveryKey, description.replace("AAAAAAAAAAAAAAAAAAAAAA==", "AAAA"))
        }
        assertThat(secretStorageKeyId("""{"key":"test-key","extra":true}""")).isEqualTo("test-key")
        assertThrows(IllegalArgumentException::class.java) { secretStorageKeyId("""{"key":""}""") }
    }
}
