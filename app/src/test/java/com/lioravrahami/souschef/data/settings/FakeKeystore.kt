package com.lioravrahami.souschef.data.settings

import org.junit.rules.ExternalResource
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStore
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Stands in for the secure hardware of a phone, which tests do not have. It knows exactly one key; that is all the app needs.
 * Use as a rule.
 */
class FakeKeystore : ExternalResource() {
    override fun before() {
        broken = false
        Security.addProvider(FakeProvider())
    }

    override fun after() = Security.removeProvider(NAME)

    companion object {
        private const val NAME = "AndroidKeyStore"

        @Volatile
        private var key: SecretKey? = null

        /** While true the hardware refuses to work, as it does on some phones after a restore. */
        @Volatile
        var broken = false
    }

    @Suppress("DEPRECATION")
    private class FakeProvider : Provider(NAME, 1.0, "for tests") {
        init {
            put("KeyStore.$NAME", Store::class.java.name)
            put("KeyGenerator.AES", Generator::class.java.name)
        }
    }

    class Generator : KeyGeneratorSpi() {
        override fun engineInit(random: SecureRandom?) = Unit
        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) = Unit
        override fun engineInit(keysize: Int, random: SecureRandom?) = Unit
        override fun engineGenerateKey(): SecretKey {
            check(!broken) { "The secure hardware is on strike" }
            return SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES").also { key = it }
        }
    }

    class Store : KeyStoreSpi() {
        override fun engineGetEntry(alias: String?, protParam: KeyStore.ProtectionParameter?): KeyStore.Entry? {
            check(!broken) { "The secure hardware is on strike" }
            return key?.let { KeyStore.SecretKeyEntry(it) }
        }

        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
        override fun engineGetKey(alias: String?, password: CharArray?): Key? = key
        override fun engineContainsAlias(alias: String?) = key != null
        override fun engineSize() = if (key == null) 0 else 1
        override fun engineAliases(): Enumeration<String> = Collections.emptyEnumeration()
        override fun engineIsKeyEntry(alias: String?) = key != null
        override fun engineIsCertificateEntry(alias: String?) = false
        override fun engineGetCertificateChain(alias: String?): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String?): Certificate? = null
        override fun engineGetCreationDate(alias: String?): Date? = null
        override fun engineGetCertificateAlias(cert: Certificate?): String? = null
        override fun engineSetKeyEntry(alias: String?, key: Key?, password: CharArray?, chain: Array<out Certificate>?) = Unit
        override fun engineSetKeyEntry(alias: String?, key: ByteArray?, chain: Array<out Certificate>?) = Unit
        override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) = Unit
        override fun engineDeleteEntry(alias: String?) = Unit
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    }
}
