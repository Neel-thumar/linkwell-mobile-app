package com.linkwell.app.data

import android.content.SharedPreferences
import com.linkwell.core.crypto.Enc1Key
import com.linkwell.core.hub.CapabilitiesResponse
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chat keys on the phone are the only copy: a bad moment of the Android Keystore must not cost any of them. */
class SecureStoreTest {
  private class Masters : MasterKeys {
    val made = mutableMapOf<String, SecretKey>()
    val created = mutableListOf<String>()
    /** The Keystore says "no such key" this many times, although it is there. */
    var away = 0
    var broken = false
    override fun find(alias: String): SecretKey? {
      if (broken) error("keystore")
      if (away > 0 && alias in made) { away--; return null }
      return made[alias]
    }
    override fun create(alias: String): SecretKey {
      if (broken) error("keystore")
      created += alias
      return KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { made[alias] = it }
    }
  }

  private val prefs = MapPrefs()
  private val masters = Masters()
  /** A new process: no handle or key is held in memory. */
  private fun store() = SecureStore(prefs, masters)
  private fun keys() = SecureChatKeys(store())
  private val a = Enc1Key.generate(); private val b = Enc1Key.generate(); private val c = Enc1Key.generate()
  private fun ids(k: SecureChatKeys) = runBlocking { k.history("c1").map { it.keyId } }

  @Test fun `values survive a restart in the known format`() {
    store().put("token", "secret")
    assertEquals("secret", store().get("token"))
    assertFalse(prefs.map["token"].toString().contains(':')); assertEquals(listOf("linkwell_secure_store"), masters.created)
  }

  @Test fun `a master key that seems missing for a moment is waited for`() {
    store().put("token", "secret")
    masters.away = 2
    store().put("other", "x")
    assertEquals(1, masters.created.size); assertEquals("secret", store().get("token"))
  }

  @Test fun `a master key that stays missing is never made again under its name`() {
    store().put("token", "secret")
    masters.away = 1000
    val s = store(); s.put("other", "x")
    assertEquals("x", s.get("other")); assertNull(s.get("token")); assertTrue(prefs.map["other"].toString().startsWith("2:"))
    masters.away = 0 // it was there all along
    assertEquals("secret", store().get("token")); assertEquals("x", store().get("other"))
    store().put("third", "y"); assertFalse(prefs.map["third"].toString().contains(':'))
  }

  @Test fun `a new key while the old ones cannot be read moves them aside, and they come back`() = runBlocking {
    keys().apply { save("c1", a); save("c1", b) }
    masters.away = 1000
    keys().save("c1", c)
    masters.away = 0
    assertEquals(c.keyId, keys().key("c1")!!.keyId)
    assertEquals(setOf(a.keyId, b.keyId, c.keyId), ids(keys()).toSet())
    keys().saveOlder("c1", Enc1Key.generate()); assertEquals(4, ids(keys()).size)
  }

  @Test fun `an old code scanned while the current key cannot be read does not take its place`() = runBlocking {
    keys().save("c1", b)
    masters.away = 1000
    keys().saveOlder("c1", a)
    masters.away = 0
    assertEquals(listOf(b.keyId, a.keyId), ids(keys()))
  }

  @Test fun `a broken keystore changes nothing`() = runBlocking {
    keys().save("c1", a)
    val before = prefs.map.toMap()
    masters.broken = true
    assertTrue(runCatching { keys().save("c1", b) }.isFailure)
    assertEquals(before, prefs.map); assertNull(keys().key("c1"))
    masters.broken = false
    assertEquals(a.keyId, keys().key("c1")!!.keyId)
  }

  @Test fun `keys are ordered and kept as before`() = runBlocking {
    val k = keys()
    k.saveOlder("c1", a); assertEquals(a.keyId, k.key("c1")!!.keyId) // the only one is the current one
    k.save("c1", b); k.saveOlder("c1", c); k.save("c1", b); k.saveOlder("c1", a)
    assertEquals(listOf(b.keyId, a.keyId, c.keyId), ids(k)); assertEquals(setOf("c1"), k.all().keys)
    k.setPendingKeyId("c1", c.keyId); assertEquals(c.keyId, keys().pendingKeyId("c1")); assertEquals(setOf("c1"), keys().all().keys)
    assertTrue(keys().settle("c1", c.keyId)); assertNull(keys().pendingKeyId("c1")); assertEquals(listOf(c.keyId, b.keyId, a.keyId), ids(keys()))
  }

  @Test fun `an identity that cannot be read for a moment is not taken for signed out`() {
    val id = com.linkwell.core.account.Identity("https://h", "d1", "Phone", "t", "priya", password = null, appToken = "x")
    IdentityRepository(store()).save(id)
    masters.away = 3
    assertEquals(id, IdentityRepository(store()).load())
    assertNull(IdentityRepository(SecureStore(MapPrefs(), masters)).load())
  }

  @Test fun `whether the sign-in is linked is kept with it`() {
    val id = com.linkwell.core.account.Identity("https://h", "d1", "Phone", "t", "priya", password = null, appToken = "x", linked = true)
    IdentityRepository(store()).save(id); assertEquals(id, IdentityRepository(store()).load())
    IdentityRepository(store()).save(id.copy(appToken = "y", linked = false)); assertEquals(false, IdentityRepository(store()).load()!!.linked)
  }

  @Test fun `sign-up links are stored encrypted and go one by one`() = kotlinx.coroutines.runBlocking {
    val kept = SecureSignUpTokens(store())
    kept.put("i1", "hubi_ONE"); kept.put("i2", "hubi_TWO")
    assertTrue(prefs.map.values.none { "hubi_" in it.toString() })
    assertEquals(setOf("i1", "i2"), SecureSignUpTokens(store()).ids()); assertEquals("hubi_ONE", SecureSignUpTokens(store()).get("i1"))
    kept.put("i1", null); assertEquals(setOf("i2"), kept.ids()); assertNull(kept.get("i1"))
  }

  @Test fun `what a hub can do is known at the next start`() {
    HubMemory(prefs).remember("https://h", CapabilitiesResponse(features = listOf("blobs", "changes")))
    val caps = HubMemory(prefs).capabilities("https://h")!!
    assertTrue(caps.blobs && caps.fromHub); assertNull(HubMemory(prefs).capabilities("https://other"))
    HubMemory(prefs).remember("https://h", null); assertNull(HubMemory(prefs).capabilities("https://h"))
    assertNotNull(prefs)
  }
}

/** Preferences in memory; strings only. */
internal class MapPrefs : SharedPreferences {
  val map = linkedMapOf<String, Any?>()
  override fun getAll(): MutableMap<String, *> = map.toMutableMap()
  override fun getString(key: String, def: String?): String? = map[key] as String? ?: def
  override fun contains(key: String) = key in map
  override fun edit() = object : SharedPreferences.Editor {
    private val puts = linkedMapOf<String, String?>(); private var clear = false
    override fun putString(key: String, value: String?) = apply { puts[key] = value }
    override fun remove(key: String) = apply { puts[key] = null }
    override fun clear() = apply { clear = true }
    override fun commit(): Boolean {
      if (clear) map.clear()
      for ((k, v) in puts) if (v == null) map.remove(k) else map[k] = v
      return true
    }
    override fun apply() { commit() }
    override fun putStringSet(key: String, values: MutableSet<String>?) = throw UnsupportedOperationException()
    override fun putInt(key: String, value: Int) = throw UnsupportedOperationException()
    override fun putLong(key: String, value: Long) = throw UnsupportedOperationException()
    override fun putFloat(key: String, value: Float) = throw UnsupportedOperationException()
    override fun putBoolean(key: String, value: Boolean) = throw UnsupportedOperationException()
  }
  override fun getStringSet(key: String, def: MutableSet<String>?) = throw UnsupportedOperationException()
  override fun getInt(key: String, def: Int) = throw UnsupportedOperationException()
  override fun getLong(key: String, def: Long) = throw UnsupportedOperationException()
  override fun getFloat(key: String, def: Float) = throw UnsupportedOperationException()
  override fun getBoolean(key: String, def: Boolean) = throw UnsupportedOperationException()
  override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
  override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
}
