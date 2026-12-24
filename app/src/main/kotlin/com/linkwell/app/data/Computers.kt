package com.linkwell.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.linkwell.core.terminal.PairedComputer
import com.linkwell.core.terminal.PhoneKey
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** The computers whose terminals this phone may open. Stored encrypted: they hold the wake secret. Call off the main thread. */
class Computers(private val secure: SecureStore) {
  private val json = Json { ignoreUnknownKeys = true }
  private val _all = MutableStateFlow<List<PairedComputer>?>(null)
  /** Null until [load]. */
  val all: StateFlow<List<PairedComputer>?> = _all

  @Synchronized fun load(): List<PairedComputer> = _all.value ?: read().also { _all.value = it }
  @Synchronized fun add(c: PairedComputer) = save(load().filter { it.id != c.id } + c)
  @Synchronized fun remove(id: String) = save(load().filter { it.id != id })
  /** After sign-out: the store is already empty. The key goes too, so a computer that still knows it knows nobody. */
  @Synchronized fun forget() { _all.value = emptyList(); runCatching { TerminalKey.delete() } }

  private fun read() = secure.get(NAME)?.let { runCatching { json.decodeFromString<List<PairedComputer>>(it) }.getOrNull() }.orEmpty()
  private fun save(list: List<PairedComputer>) { secure.put(NAME, json.encodeToString(list)); _all.value = list }

  private companion object { const val NAME = "computers" }
}

/** This phone's key for computers: made in the phone's Keystore, cannot leave it. */
class TerminalKey : PhoneKey {
  private val store = keystore()

  init {
    if (!store.containsAlias(ALIAS)) KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
      initialize(
        KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
          .setDigests(KeyProperties.DIGEST_SHA256).build(),
      )
      generateKeyPair()
    }
  }

  override val public get() = store.getCertificate(ALIAS).publicKey as ECPublicKey

  override fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
    initSign(store.getKey(ALIAS, null) as PrivateKey); update(data); sign()
  }

  companion object {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "terminal"
    private fun keystore() = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    fun delete() = keystore().deleteEntry(ALIAS)
  }
}
